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
uniform vec4 CamafyCloudFog;

in vec4 vertexColor;
in float vertexDistance;
in vec2 camafyRelXZ;
in float camafyDistance;

out vec4 fragColor;

// Camafy's storm clouds: a cell's shade at a cloud fragment, fading from the cell's core (cell.z, blocks from its
// centre) to past its edge (cell.w); cell.xy is the centre relative to the camera, shade.a how far the colour moves
// to its own luminance times shade.rgb (vanilla's rain: 0.6 grey by 0.95).
vec3 camafy_storm(vec3 c, vec2 p, vec4 cell, vec4 shade) {
    if (shade.a <= 0.0) {
        return c;
    }
    float t = 1.0 - smoothstep(cell.z, cell.w, length(p - cell.xy));
    float lum = dot(c, vec3(0.3, 0.59, 0.11));
    return mix(c, lum * shade.rgb, shade.a * t);
}

// Camafy's clouds in weather fog: how far a cloud fragment has faded into the fog a weather pulled in, by its real
// distance from the camera (fog.x start, fog.y end, fog.z how far the weather pulled the view in; 0: none).
float camafy_weather_fog(float d, vec4 fog) {
    if (fog.z <= 0.0 || fog.y <= fog.x) {
        return 0.0;
    }
    return fog.z * clamp((d - fog.x) / (fog.y - fog.x), 0.0, 1.0);
}

vec3 camafy_storms(vec3 c, vec2 p) {
    c = camafy_storm(c, p, CamafyStormCell0, CamafyStormShade0);
    c = camafy_storm(c, p, CamafyStormCell1, CamafyStormShade1);
    c = camafy_storm(c, p, CamafyStormCell2, CamafyStormShade2);
    c = camafy_storm(c, p, CamafyStormCell3, CamafyStormShade3);
    c = camafy_storm(c, p, CamafyStormCell4, CamafyStormShade4);
    c = camafy_storm(c, p, CamafyStormCell5, CamafyStormShade5);
    c = camafy_storm(c, p, CamafyStormCell6, CamafyStormShade6);
    c = camafy_storm(c, p, CamafyStormCell7, CamafyStormShade7);
    return c;
}

void main() {
    vec4 color = vertexColor * ColorModulator;

    if (color.a < 0.1) {
        discard;
    }
    float weatherFog = camafy_weather_fog(camafyDistance, CamafyCloudFog);
    if (weatherFog >= 0.995) {
        discard;
    }
    color.rgb = mix(camafy_storms(color.rgb, camafyRelXZ), FogColor.rgb, weatherFog);
    color.a *= 1.0 - weatherFog;

    float width = FogEnd - FogStart;
    float newWidth = width * 4.0;
    float fade = linear_fog_fade(vertexDistance, FogStart, FogStart + newWidth) * FogColor.a;
    fragColor = vec4(mix(FogColor.rgb, color.rgb, 0.7), clamp(color.a * fade, 0.0, 1.0));
}
