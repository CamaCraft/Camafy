package net.camacraft.camafy.compat.chunksfadein;

import org.slf4j.LoggerFactory;

/**
 * Chunks Fade In 3.0.30's lines in the LOD vertex shader of Distant Horizons 3.5 (patch {@code chunksfadein_dh35}).
 *
 * <p>Chunks Fade In adds its fade to Distant Horizons' terrain vertex shader as text, written for 3.4: it reads the
 * vertex inputs {@code vPosition} (the place in the LOD's buffer) and {@code irisData} (x: the material). Distant
 * Horizons 3.5 has no such inputs: it decodes a vertex from a record ({@code DhVertex vertex = dh_decodeVertex(...)}),
 * so the shader didn't compile and no LOD was drawn. Here the two names are put in terms of the decoded vertex: its
 * {@code position} is the same place (in blocks; the old input's wrap by 65536 is a multiple of 16 and falls out of the
 * {@code mod}), its {@code material} the same id.
 *
 * <p>Only a source that has both Chunks Fade In's lines and 3.5's decoder is touched, so any other shader, and a later
 * Chunks Fade In that writes for 3.5 itself, passes as it is.
 */
public final class ChunksFadeInDh35 {
    private static boolean said;

    private ChunksFadeInDh35() {}

    public static String vertexSource(String source) {
        if (source == null || !source.contains("cfi_chunkFadeData") || !source.contains("dh_decodeVertex(")) return source;
        if (!source.contains("vPosition") && !source.contains("irisData")) return source;
        String repaired = source.replace("vec3(vPosition.xyz)", "vertex.position").replace("irisData.x", "vertex.material");
        if (!said) {
            said = true;
            LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In on Distant Horizons 3.5: its LOD vertex shader lines read the decoded vertex{}",
                    repaired.contains("vPosition") || repaired.contains("irisData") ? " (some of its inputs are still there: the shader may not compile)" : "");
        }
        return repaired;
    }
}
