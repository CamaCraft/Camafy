package net.camacraft.camafy.compat.chunksfadein;

import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Whether the Distant Horizons jar has, in the shape 3.4.0 has it, everything Chunks Fade In's DH mixins that still apply
 * on DH 3.4 and Camafy's mixins that do the rest ({@link ChunksFadeInDhLods}) hook (0.1.145). Chunks Fade In's mixins
 * are required, so one missing member would stop DH at startup; a DH 3.4.x that moved one gets
 * {@link ChunksFadeInDh.Mode#STAND_DOWN} instead. Read from DH's jar before any of its classes loads (Mixin config time).
 */
final class ChunksFadeInDh34Shape {
    private static final String DH = "com/seibel/distanthorizons/";
    private static final String RENDER_PARAM = "L" + DH + "core/render/RenderParam;";
    private static final String API_RENDER_PARAM = "L" + DH + "api/methods/events/sharedParameterObjects/DhApiRenderParam;";
    private static final String LOD_RENDERER = DH + "core/render/renderer/LodRenderer";
    private static final String BUFFER_CONTAINER = DH + "core/dataObjects/render/bufferBuilding/LodBufferContainer";
    private static final String TERRAIN_PROGRAM = DH + "common/render/openGl/terrain/GlDhTerrainShaderProgram_forge";
    private static final String TERRAIN_RENDERER = DH + "common/render/openGl/GlDhTerrainRenderer_forge";
    private static final String META_RENDERER = DH + "common/render/openGl/GlDhMetaRenderer_forge";
    private static final String SSAO = DH + "common/render/openGl/postProcessing/ssao/GlDhSSAOShader_forge";
    private static final String SSAO_APPLY = DH + "common/render/openGl/postProcessing/ssao/GlDhSSAOApplyShader_forge";
    private static final String SHADER_PROGRAM = DH + "common/render/openGl/glObject/shader/GlShaderProgram";
    private static final String BUFFERS = "()[L" + DH + "api/interfaces/render/renderDef/objects/IDhApiVertexBufferWrapper;";

    private final ModFileInfo jar;
    private final Map<String, ClassNode> classes = new HashMap<>();

    private ChunksFadeInDh34Shape(ModFileInfo jar) {
        this.jar = jar;
    }

    private Path resource(String path) {
        return jar.getFile().findResource(path.split("/"));
    }

    /** Null when everything is there; otherwise what is missing. */
    static String missing() {
        try {
            LoadingModList mods = LoadingModList.get();
            ModFileInfo file = mods == null ? null : mods.getModFileById("distanthorizons");
            if (file == null) return "Distant Horizons' jar";
            return new ChunksFadeInDh34Shape(file).check();
        } catch (Throwable t) {
            return "a readable Distant Horizons jar (" + t + ")";
        }
    }

    private String check() throws Exception {
        String renderTerrain = "(" + RENDER_PARAM + "L" + DH + "core/wrapperInterfaces/minecraft/IProfilerWrapper;Z)V";
        String[][] fields = {
                {BUFFER_CONTAINER, "pos", "J"},
                {BUFFER_CONTAINER, "minCornerBlockPos", "L" + DH + "api/objects/math/DhApiVec3i;"},
                {TERRAIN_PROGRAM, "uClipDistance", "I"},
                {TERRAIN_RENDERER, "terrainShaderProgram", "L" + TERRAIN_PROGRAM + ";"},
                {META_RENDERER, "shaderProgramForThisFrame", "L" + DH + "api/interfaces/override/rendering/IDhApiShaderProgram;"},
                {SSAO, "INSTANCE", "L" + SSAO + ";"},
                {SSAO_APPLY, "INSTANCE", "L" + SSAO_APPLY + ";"},
        };
        for (String[] f : fields) {
            if (field(f[0], f[1], f[2]) == null) return f[0] + "." + f[1];
        }
        String[][] methods = {
                {BUFFER_CONTAINER, "getVboOpaqueWrappers", BUFFERS},
                {BUFFER_CONTAINER, "getVboTransparentWrappers", BUFFERS},
                {BUFFER_CONTAINER, "getVboWithoutSsaoWrappers", BUFFERS},
                {TERRAIN_PROGRAM, "render", "(" + RENDER_PARAM + "L" + DH + "api/enums/rendering/EDhApiTerrainRenderPass;L" + DH + "api/objects/util/IDhApiReadOnlyList;)V"},
                {TERRAIN_PROGRAM, "bind", "()V"},
                {TERRAIN_PROGRAM, "unbind", "()V"},
                {TERRAIN_PROGRAM, "fillUniformData", "(" + API_RENDER_PARAM + ")V"},
                {META_RENDERER, "getActiveColorTextureId", "()I"},
                {SSAO, "onInit", "()V"},
                {SSAO, "onApplyUniforms", "(" + RENDER_PARAM + ")V"},
                {SSAO, "onRender", "(" + RENDER_PARAM + ")V"},
                {SSAO_APPLY, "onInit", "()V"},
                {SSAO_APPLY, "onApplyUniforms", "(" + RENDER_PARAM + ")V"},
                {SSAO_APPLY, "onRender", "(" + RENDER_PARAM + ")V"},
                {DH + "core/pos/DhSectionPos", "getChunkWidth", "(J)I"},
        };
        for (String[] m : methods) {
            if (method(m[0], m[1], m[2]) == null) return m[0] + "." + m[1] + m[2];
        }
        String[][] calls = {
                {LOD_RENDERER, "renderTerrain", renderTerrain, LOD_RENDERER, "renderTerrain",
                        "(L" + DH + "api/interfaces/render/renderDef/IDhApiTerrainRenderer;L" + DH + "core/render/RenderBufferHandler;" + RENDER_PARAM
                                + "L" + DH + "api/enums/rendering/EDhApiTerrainRenderPass;)V"},
                {LOD_RENDERER, "renderTerrain", renderTerrain, DH + "api/interfaces/render/renderDef/IDhApiMetaRenderer", "runRenderPassCleanup",
                        "(" + API_RENDER_PARAM + ")V"},
                {META_RENDERER, "setGLState", "(" + API_RENDER_PARAM + "Z)V", DH + "lwjgl/ILWJGLService", "glClearDepth", "(D)V"},
                {SSAO_APPLY, "onRender", "(" + RENDER_PARAM + ")V", DH + "common/render/openGl/postProcessing/GlScreenQuad", "render", "()V"},
                {SHADER_PROGRAM, "<init>", "(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;)V",
                        DH + "common/render/openGl/glObject/shader/GlShader", "<init>", "(ILjava/lang/String;)V"},
        };
        for (String[] c : calls) {
            if (!calls(c[0], c[1], c[2], c[3], c[4], c[5])) return c[0] + "." + c[1] + " calling " + c[3] + "." + c[4];
        }
        ClassNode program = node(TERRAIN_PROGRAM);
        if (program == null || !SHADER_PROGRAM.equals(program.superName)) return TERRAIN_PROGRAM + " extending GlShaderProgram";
        // what Chunks Fade In's terrain shader patches look for (its injector throws on a missing anchor)
        String[][] anchors = {
                {"assets/distanthorizons/shaders/terrain/gl/vert.vert", "vertexWorldPos = "},
                {"assets/distanthorizons/shaders/terrain/gl/frag.frag", "out vec4 fragColor;"},
                {"assets/distanthorizons/shaders/terrain/gl/frag.frag", "fragColor = vertexColor;"},
                {"assets/distanthorizons/shaders/terrain/gl/frag.frag", "viewDist < uClipDistance && uClipDistance > 0.0"},
                {"assets/distanthorizons/shaders/terrain/gl/frag.frag", "if (uDitherDhRendering)"},
        };
        for (String[] a : anchors) {
            Path p = resource(a[0]);
            if (!Files.exists(p) || !Files.readString(p, StandardCharsets.UTF_8).contains(a[1])) return a[0] + " with \"" + a[1] + "\"";
        }
        return null;
    }

    private ClassNode node(String name) throws Exception {
        if (classes.containsKey(name)) return classes.get(name);
        Path p = resource(name + ".class");
        ClassNode node = null;
        if (Files.exists(p)) {
            node = new ClassNode();
            new ClassReader(Files.readAllBytes(p)).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        classes.put(name, node);
        return node;
    }

    private FieldNode field(String owner, String name, String desc) throws Exception {
        ClassNode node = node(owner);
        if (node == null) return null;
        for (FieldNode f : node.fields) if (f.name.equals(name) && f.desc.equals(desc)) return f;
        return null;
    }

    private MethodNode method(String owner, String name, String desc) throws Exception {
        ClassNode node = node(owner);
        if (node == null) return null;
        for (MethodNode m : node.methods) if (m.name.equals(name) && m.desc.equals(desc)) return m;
        return null;
    }

    private boolean calls(String owner, String name, String desc, String callOwner, String callName, String callDesc) throws Exception {
        MethodNode m = method(owner, name, desc);
        if (m == null) return false;
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(callOwner) && call.name.equals(callName) && call.desc.equals(callDesc)) {
                return true;
            }
        }
        return false;
    }
}
