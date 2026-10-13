#version 150

#moj_import <fog.glsl>

// Embeddium's clouds shader (custom cloud fog by Balint, for Sodium), the colour shaded by Camafy's storm cells
// before fog.

uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform vec4 FogColor;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 CamafyStormCell0;
uniform vec4 CamafyStormShade0;
uniform vec4 CamafyStormCell1;
uniform vec4 CamafyStormShade1;
uniform vec4 CamafyStormCell2;
uniform vec4 CamafyStormShade2;
uniform vec4 CamafyStormCell3;
uniform vec4 CamafyStormShade3;
uniform vec4 CamafyStormCell4;
uniform vec4 CamafyStormShade4;
uniform vec4 CamafyStormCell5;
uniform vec4 CamafyStormShade5;
uniform vec4 CamafyStormCell6;
uniform vec4 CamafyStormShade6;
uniform vec4 CamafyStormCell7;
uniform vec4 CamafyStormShade7;
uniform vec4 CamafyStormCell8;
uniform vec4 CamafyStormShade8;
uniform vec4 CamafyStormCell9;
uniform vec4 CamafyStormShade9;
uniform vec4 CamafyStormCell10;
uniform vec4 CamafyStormShade10;
uniform vec4 CamafyStormCell11;
uniform vec4 CamafyStormShade11;
uniform vec4 CamafyStormCell12;
uniform vec4 CamafyStormShade12;
uniform vec4 CamafyStormCell13;
uniform vec4 CamafyStormShade13;
uniform vec4 CamafyStormCell14;
uniform vec4 CamafyStormShade14;
uniform vec4 CamafyStormCell15;
uniform vec4 CamafyStormShade15;
uniform vec4 CamafyCloudFog;

in vec4 vertexColor;
in float vertexDistance;
in vec3 camafyRel;

out vec4 fragColor;

// Camafy's storm clouds: a cell's shade at a cloud fragment, fading from the cell's core (cell.z, blocks from its
// centre) to past its edge (cell.w); cell.xy is the centre relative to the camera, shade.a how far the colour moves
// to its own luminance times shade.rgb (vanilla's rain: 0.6 grey by 0.95).
// The shade also thickens the clouds (.a: the strongest shade so far): a storm's clouds hide the stars behind them.
vec4 camafy_storm(vec4 c, vec2 p, vec4 cell, vec4 shade) {
    if (shade.a <= 0.0) {
        return c;
    }
    float t = shade.a * (1.0 - smoothstep(cell.z, cell.w, length(p - cell.xy)));
    float lum = dot(c.rgb, vec3(0.3, 0.59, 0.11));
    return vec4(mix(c.rgb, lum * shade.rgb, t), max(c.a, t));
}

// Camafy's clouds in weather fog: how far a cloud fragment (rel: from the camera) has faded into the fog a weather
// pulled in (fog.x start, fog.y end, fog.z how far the weather pulled the view in, 0: none; fog.w how much that
// weather covers the sky). Fog that covers the sky (heavy fog, smog, a whiteout) hides the clouds by their distance
// through the air; rain only across the ground: the cloud base overhead shows, the clouds toward the horizon fade
// (by twice their height over the camera at least, so they show down to about 27 degrees above the horizon).
float camafy_weather_fog(vec3 rel, vec4 fog) {
    if (fog.z <= 0.0 || fog.y <= fog.x) {
        return 0.0;
    }
    float through = clamp((length(rel) - fog.x) / (fog.y - fog.x), 0.0, 1.0);
    float reach = max(fog.y, 2.0 * abs(rel.y));
    float across = smoothstep(max(fog.x, 0.3 * reach), reach, length(rel.xz));
    return fog.z * mix(across, through, clamp(fog.w, 0.0, 1.0));
}

vec4 camafy_storms(vec4 c, vec2 p) {
    c = camafy_storm(c, p, CamafyStormCell0, CamafyStormShade0);
    c = camafy_storm(c, p, CamafyStormCell1, CamafyStormShade1);
    c = camafy_storm(c, p, CamafyStormCell2, CamafyStormShade2);
    c = camafy_storm(c, p, CamafyStormCell3, CamafyStormShade3);
    c = camafy_storm(c, p, CamafyStormCell4, CamafyStormShade4);
    c = camafy_storm(c, p, CamafyStormCell5, CamafyStormShade5);
    c = camafy_storm(c, p, CamafyStormCell6, CamafyStormShade6);
    c = camafy_storm(c, p, CamafyStormCell7, CamafyStormShade7);
    c = camafy_storm(c, p, CamafyStormCell8, CamafyStormShade8);
    c = camafy_storm(c, p, CamafyStormCell9, CamafyStormShade9);
    c = camafy_storm(c, p, CamafyStormCell10, CamafyStormShade10);
    c = camafy_storm(c, p, CamafyStormCell11, CamafyStormShade11);
    c = camafy_storm(c, p, CamafyStormCell12, CamafyStormShade12);
    c = camafy_storm(c, p, CamafyStormCell13, CamafyStormShade13);
    c = camafy_storm(c, p, CamafyStormCell14, CamafyStormShade14);
    c = camafy_storm(c, p, CamafyStormCell15, CamafyStormShade15);
    return c;
}

void main() {
    vec4 color = vertexColor * ColorModulator;

    if (color.a < 0.1) {
        discard;
    }
    float weatherFog = camafy_weather_fog(camafyRel, CamafyCloudFog);
    if (weatherFog >= 0.995) {
        discard;
    }
    vec4 storms = camafy_storms(vec4(color.rgb, 0.0), camafyRel.xz);
    color.rgb = mix(storms.rgb, FogColor.rgb, weatherFog);
    color.a = mix(color.a, 1.0, storms.a) * (1.0 - weatherFog);

    // Embeddium sets the clouds' own fog from the cloud distance, not from the terrain fog the weather pulled in
    float width = FogEnd - FogStart;
    float newWidth = width * 4.0;
    float fade = linear_fog_fade(vertexDistance, FogStart, FogStart + newWidth) * FogColor.a;
    fragColor = vec4(mix(FogColor.rgb, color.rgb, 0.7), clamp(color.a * fade, 0.0, 1.0));
}
