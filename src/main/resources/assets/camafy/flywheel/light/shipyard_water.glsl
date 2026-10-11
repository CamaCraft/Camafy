// Camafy's instanced ships: meshes baked white where a block or liquid takes the biome's water colour (0.1.36), multiplied here by the ship's.
#include "camafy:light/shipyard_common.glsl"

void flw_shaderLight() {
    flw_fragColor.rgb *= camafy_shipWater;
    camafy_shipShaderLight();
}
