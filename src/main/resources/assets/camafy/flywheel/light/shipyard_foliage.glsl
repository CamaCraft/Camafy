// Camafy's instanced ships: meshes baked white where a block takes the biome's foliage colour (0.1.36), multiplied here by the ship's.
#include "camafy:light/shipyard_common.glsl"

void flw_shaderLight() {
    flw_fragColor.rgb *= camafy_shipFoliage;
    camafy_shipShaderLight();
}
