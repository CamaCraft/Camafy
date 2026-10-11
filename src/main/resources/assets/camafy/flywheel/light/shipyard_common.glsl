// Camafy's instanced ships (client.vs.instancing), the part shipyard.glsl and its tinted variants (0.1.36:
// shipyard_grass.glsl, shipyard_foliage.glsl, shipyard_water.glsl) share: each fragment takes its ship's own light, the light of the shipyard
// cells its ship's blocks stand in, as Valkyrien Skies' own draw of the ship does (its chunk meshes are baked with it,
// and Lively Lighting puts the world's lamps and held lights there as real light blocks).
//
// camafy_shipLight is Flywheel 1.0.6's flw_light (internal/light_lut.glsl) with one change: the block position is the
// fragment's position in its ship's model (camafy_shipPos, a small float) plus that ship's corner in the shipyard as
// integers (camafy_shipCorner). flw_light adds flw_renderOrigin to a float position instead, and a shipyard position
// (tens of millions of blocks out) doesn't fit a float to the block. FlywheelShips checks that Flywheel's light_lut.glsl
// still has the pieces used here before any ship is instanced.
#include "flywheel:internal/light_lut.glsl"

in vec3 camafy_shipPos;
in vec3 camafy_shipNormal;
flat in ivec3 camafy_shipCorner;
// the ship's biome colours (0.1.36), each multiplied in by the light shader of the meshes that tint takes
flat in vec3 camafy_shipGrass;
flat in vec3 camafy_shipFoliage;
flat in vec3 camafy_shipWater;

bool camafy_shipLight(vec3 worldPos, ivec3 corner, vec3 normal, out FlwLightAo light) {
    // Always use the section of the block we are contained in to ensure accuracy.
    // We don't want to interpolate between sections, but also we might not be able
    // to rely on the existence neighboring sections, so don't do any extra rounding here.
    ivec3 blockPos = ivec3(floor(worldPos)) + corner;

    uint lightSectionIndex;
    if (_flw_chunkCoordToSectionIndex(blockPos >> 4, lightSectionIndex)) {
        return false;
    }
    // The offset of the section in the light buffer.
    uint sectionOffset = lightSectionIndex * _FLW_LIGHT_SECTION_SIZE_INTS;

    // The block's position in the section adjusted into 18x18x18 space
    ivec3 blockInSectionPos = (blockPos & 0xF) + 1;

    // Directly trilerp as if sampling a texture
    #if _FLW_LIGHT_SMOOTHNESS == 1

    // The lowest corner of the 2x2x2 area we'll be trilinear interpolating.
    // The ugly bit on the end evaluates to -1 or 0 depending on which side of 0.5 we are.
    uvec3 lowestCorner = blockInSectionPos + ivec3(floor(fract(worldPos) - 0.5));

    // The distance our fragment is from the center of the lowest corner.
    vec3 interpolant = fract(worldPos - 0.5);

    // Fetch everything for trilinear interpolation
    // Hypothetically we could re-order these and do some calculations in-between fetches
    // to help with latency hiding, but the compiler should be able to do that for us.
    vec2 light000 = vec2(_flw_lightAt(sectionOffset, lowestCorner));
    vec2 light100 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(1, 0, 0)));
    vec2 light001 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(0, 0, 1)));
    vec2 light101 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(1, 0, 1)));
    vec2 light010 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(0, 1, 0)));
    vec2 light110 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(1, 1, 0)));
    vec2 light011 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(0, 1, 1)));
    vec2 light111 = vec2(_flw_lightAt(sectionOffset, lowestCorner + uvec3(1, 1, 1)));

    vec2 light00 = mix(light000, light001, interpolant.z);
    vec2 light01 = mix(light010, light011, interpolant.z);
    vec2 light10 = mix(light100, light101, interpolant.z);
    vec2 light11 = mix(light110, light111, interpolant.z);

    vec2 light0 = mix(light00, light01, interpolant.y);
    vec2 light1 = mix(light10, light11, interpolant.y);

    light.light = mix(light0, light1, interpolant.x) * _FLW_LIGHT_NORMALIZER;
    light.ao = 1.;

    // Lighting and AO accurate to chunk baking
    #elif _FLW_LIGHT_SMOOTHNESS == 2

    uint solid = _flw_fetchSolid3x3x3(sectionOffset, blockInSectionPos);

    if (solid == _FLW_COMPLETELY_SOLID) {
        // No point in doing any work if the entire 3x3x3 volume around us is filled.
        // Kinda rare but this may happen if our fragment is in the middle of a lot of tinted glass
        light.light = vec2(0.);
        light.ao = _flw_validCountToAo(0.);
        return true;
    }

    // Fetch everything in a 3x3x3 area centered around the block.
    uint[27] lights = _flw_fetchLight3x3x3(sectionOffset, blockInSectionPos, solid);

    // As vanilla's smooth lighting blends a face's corners (ModelBlockRenderer.AmbientOcclusionFace.blend), and so
    // Valkyrien Skies' draw of the ship: a cell round the corner with no light at all (block and sky 0) counts as the
    // cell in front of the face. Flywheel averages it in as dark, and a ship next to a cell its light never reached
    // got faces shaded from bright to black across (0.1.36).
    uint centre = lights[13] & 0xFFFFFu;
    for (int i = 0; i < 27; i++) {
        if ((lights[i] & 0xFFFFFu) == 0u) {
            lights[i] |= centre;
        }
    }

    vec3 interpolant = fract(worldPos);

    // Average the light in relevant directions at each corner, skipping directions that would have no influence

    vec3 lightX;
    if (normal.x > _FLW_EPSILON) {
        lightX = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(1u, 0u, 0u), _flw_index3x3x3(1u, 0u, 1u), _flw_index3x3x3(1u, 1u, 0u), _flw_index3x3x3(1u, 1u, 1u), 1u);
    } else if (normal.x < -_FLW_EPSILON) {
        lightX = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(0u, 0u, 0u), _flw_index3x3x3(0u, 0u, 1u), _flw_index3x3x3(0u, 1u, 0u), _flw_index3x3x3(0u, 1u, 1u), 1u);
    } else {
        lightX = vec3(0.);
    }

    vec3 lightZ;
    if (normal.z > _FLW_EPSILON) {
        lightZ = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(0u, 0u, 1u), _flw_index3x3x3(0u, 1u, 1u), _flw_index3x3x3(1u, 0u, 1u), _flw_index3x3x3(1u, 1u, 1u), 2u);
    } else if (normal.z < -_FLW_EPSILON) {
        lightZ = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(0u, 0u, 0u), _flw_index3x3x3(0u, 1u, 0u), _flw_index3x3x3(1u, 0u, 0u), _flw_index3x3x3(1u, 1u, 0u), 2u);
    } else {
        lightZ = vec3(0.);
    }

    vec3 lightY;
    if (normal.y > _FLW_EPSILON) {
        lightY = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(0u, 1u, 0u), _flw_index3x3x3(0u, 1u, 1u), _flw_index3x3x3(1u, 1u, 0u), _flw_index3x3x3(1u, 1u, 1u), 4u);
    } else if (normal.y < -_FLW_EPSILON) {
        lightY = _flw_lightForDirection(lights, interpolant, _flw_index3x3x3(0u, 0u, 0u), _flw_index3x3x3(0u, 0u, 1u), _flw_index3x3x3(1u, 0u, 0u), _flw_index3x3x3(1u, 0u, 1u), 4u);
    } else {
        lightY = vec3(0.);
    }

    vec3 n2 = normal * normal;
    vec3 lightAo = lightX * n2.x + lightY * n2.y + lightZ * n2.z;

    light.light = lightAo.xy;
    light.ao = lightAo.z;

    // Entirely flat lighting, the lowest setting and a fallback in case an invalid option is set
    #else

    light.light = vec2(_flw_lightAt(sectionOffset, blockInSectionPos)) * _FLW_LIGHT_NORMALIZER;
    light.ao = 1.;

    #endif

    return true;
}

/// The fragment's light (and ambient occlusion) from its ship's shipyard cells.
void camafy_shipShaderLight() {
    vec3 normal = normalize(camafy_shipNormal);
    // A block's face lies exactly between two cells. The chunk-accurate mode reads the cell in front of the face and
    // the cells round it whichever side the position rounds to, so a hair's breadth off the face is enough; the plainer
    // modes read the cell the position is in (a solid block's own cell is dark), so they are asked half a block out.
    #if _FLW_LIGHT_SMOOTHNESS == 2
    vec3 samplePos = camafy_shipPos + normal * 0.001;
    #else
    vec3 samplePos = camafy_shipPos + normal * 0.5;
    #endif

    FlwLightAo light;
    if (camafy_shipLight(samplePos, camafy_shipCorner, normal, light)) {
        // light only: the ship's ambient occlusion is in the vertex colours, baked from its own blocks as Valkyrien
        // Skies' chunk meshes have it (0.1.31 to 0.1.35 darkened every inner corner a second time here)
        flw_fragLight = max(flw_fragLight, light.light);
    }
}
