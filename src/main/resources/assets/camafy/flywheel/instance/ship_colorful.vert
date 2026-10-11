// camafy:instance/ship.vert for a Flywheel whose shaders are Colorful Lighting's: its vertex stage declares
// v_lightColor, the per-vertex colored block light its fragment stage uses in place of the white one, and every
// instance shader has to write it. Colorful Lighting's own instance shaders read it at the vertex's place in the world;
// a ship's light is in the shipyard, so it is read here in the ship's own shipyard cells (integers: the model position
// plus the ship's corner): the four cells that meet at the vertex in the layer in front of its face, averaged over the
// ones that hold light, as vanilla's smooth lighting does for a chunk mesh (a solid neighbour holds none).
// FlywheelShips picks this file only when the shaders in effect declare v_lightColor and have the sampleLightColor
// used here.
#include "colorful_lighting:colored_light.glsl"

out vec3 camafy_shipPos;
out vec3 camafy_shipNormal;
flat out ivec3 camafy_shipCorner;
// the ship's biome colours (0.1.36): the tinted meshes' light shaders (shipyard_grass.glsl...) multiply by one
flat out vec3 camafy_shipGrass;
flat out vec3 camafy_shipFoliage;
flat out vec3 camafy_shipWater;

void flw_instanceVertex(in FlwInstance i) {
    camafy_shipPos = flw_vertexPos.xyz;
    camafy_shipNormal = flw_vertexNormal;
    camafy_shipCorner = i.corner;
    camafy_shipGrass = i.grass.rgb;
    camafy_shipFoliage = i.foliage.rgb;
    camafy_shipWater = i.water.rgb;

    vec3 front = flw_vertexPos.xyz + flw_vertexNormal * 0.5;
    vec3 along = abs(flw_vertexNormal);
    vec3 side1;
    vec3 side2;
    if (along.x >= along.y && along.x >= along.z) {
        side1 = vec3(0., 0.5, 0.);
        side2 = vec3(0., 0., 0.5);
    } else if (along.y >= along.z) {
        side1 = vec3(0.5, 0., 0.);
        side2 = vec3(0., 0., 0.5);
    } else {
        side1 = vec3(0.5, 0., 0.);
        side2 = vec3(0., 0.5, 0.);
    }
    vec3 sum = vec3(0.);
    float lit = 0.;
    float alpha = 0.;
    for (int a = -1; a <= 1; a += 2) {
        for (int b = -1; b <= 1; b += 2) {
            ColoredLightFloatData cell = sampleLightColor(ivec3(floor(front + side1 * float(a) + side2 * float(b))) + i.corner, ivec2(0));
            alpha = max(alpha, cell.alpha);
            if (cell.alpha > 0. && cell.lightColor.r + cell.lightColor.g + cell.lightColor.b > 0.) {
                sum += cell.lightColor;
                lit += 1.;
            }
        }
    }
    v_lightColor.data.lightColor = lit > 0. ? sum / lit : vec3(0.);
    v_lightColor.data.skyLight = 0.;
    v_lightColor.data.alpha = alpha;

    flw_vertexPos = i.pose * flw_vertexPos;
    flw_vertexNormal = mat3(transpose(inverse(i.pose))) * flw_vertexNormal;
}
