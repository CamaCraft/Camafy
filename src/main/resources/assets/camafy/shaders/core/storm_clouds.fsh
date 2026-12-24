#version 150

#moj_import <fog.glsl>

// Vanilla's position_tex_color_normal (the cloud shader), the colour shaded by Camafy's storm cells before fog.

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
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
// Blocks over a cloud at which a rain cloud has lost its shade, 0 for never.
uniform float CamafyStormTops;
// How far the weather fog pulled the fog in (1: not at all): the clouds' own fog is put back as it was without it,
// the weather's part is camafy_weather_fog's.
uniform float CamafyFogScale;
// Backported Clouds' planet below (its PlanetBelow.current()): the planet's fade-in.
uniform float CamafyPlanetBelowAlpha;
// The planet below drawn as the ground (Space Events 0.1.11, Backported Clouds 1.0.11): its centre from the camera and its
// half width in the world's axes, and how far its edge ends the clouds (0 near the ground, 1 high up).
uniform vec4 CamafyPlanetBelow;
uniform float CamafyPlanetGround;
// x: the fade the cloud renderer draws with (Backported Clouds' CloudFade.style()): 1 its fade toward the horizon, 0 vanilla's fog.
uniform vec4 CamafyCloudFade;

in vec2 texCoord0;
in float vertexDistance;
in vec4 vertexColor;
in vec4 normal;
in vec3 camafyRel;
in vec3 camafyBent;
in float camafyTurn;

out vec4 fragColor;

// Camafy's storm clouds: a cell's shade at a cloud fragment, fading from the cell's core (cell.z, blocks from its
// centre) to past its edge (cell.w); cell.xy is the centre relative to the camera, shade.a how far the colour moves
// to its own luminance times shade.rgb (vanilla's rain: 0.6 grey by 0.95).
// The shade also thickens the clouds (.a: the strongest shade so far): a storm's clouds hide the stars behind them.
// That grey is a storm's shaded base. Over a rain cloud (shade.a above 0; below 0 is smog, dust or ash, the colour they are
// from anywhere) the camera sees its sunlit top: camafyTops takes the shade off and leaves the thickness.
float camafyTops;

vec4 camafy_storm(vec4 c, vec2 p, vec4 cell, vec4 shade) {
    if (shade.a == 0.0) {
        return c;
    }
    float t = abs(shade.a) * (1.0 - smoothstep(cell.z, cell.w, length(p - cell.xy)));
    float lum = dot(c.rgb, vec3(0.3, 0.59, 0.11));
    vec3 shaded = lum * shade.rgb;
    if (shade.a > 0.0) {
        shaded = mix(shaded, c.rgb, camafyTops);
    }
    return vec4(mix(c.rgb, shaded, t), max(c.a, t));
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


// Backported Clouds' clouds on VS Genesis' planet below (1.0.7; Camafy 0.1.62 carries it in its copies): the cloud's
// opacity goes with the planet's own fade-in (alpha) from 32 blocks off on, all of it from 96, as the far world fades
// into the planet (Space Events); the planet's painted clouds take their place.
float planet_below_fade(float distance, float alpha) {
    return 1.0 - clamp(alpha, 0.0, 1.0) * smoothstep(32.0, 96.0, distance);
}

// What is left of a cloud by the planet's rim (planet_wrap in the vertex shader has bent it round): nothing behind the
// planet, and thinning over the last of the bend.
float planet_rim(vec3 rel, vec4 planet, float ground, float turn) {
    float face = planet.y + planet.w;
    float seen = 1.0;
    if (face < -1.0 && rel.y < face) {
        vec2 at = rel.xz * (face / rel.y) - planet.xz;
        float inside = 1.0 - smoothstep(0.995, 1.0, max(abs(at.x), abs(at.y)) / max(planet.w, 1.0));
        seen = 1.0 - inside * smoothstep(0.0, 0.3, ground);
    }
    return seen * (1.0 - smoothstep(0.7, 1.15, turn));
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
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    float weatherFog = camafy_weather_fog(camafyRel, CamafyCloudFog);
    if (weatherFog >= 0.995) {
        discard;
    }
    camafyTops = CamafyStormTops > 0.0 ? smoothstep(0.0, CamafyStormTops, -camafyRel.y) : 0.0;
    vec4 storms = camafy_storms(vec4(color.rgb, 0.0), camafyRel.xz);
    color.rgb = mix(storms.rgb, FogColor.rgb, weatherFog);
    color.a = mix(color.a, 1.0, storms.a) * (1.0 - weatherFog);
    // the clouds fade into VS Genesis' planet below (Backported Clouds 1.0.7)
    float planetClip = planet_below_fade(length(camafyRel), CamafyPlanetBelowAlpha);
    // with the planet as the ground the world's clouds are its clouds: past its edge they bend down round it, and from
    // above all of them are seen (they no longer thin with their distance from the camera)
    float ground = clamp(CamafyPlanetGround, 0.0, 1.0);
    if (ground > 0.0) {
        planetClip *= planet_rim(camafyBent, CamafyPlanetBelow, ground, camafyTurn);
    }
    if (CamafyCloudFade.x > 0.5) {
        // Backported Clouds' fade toward the horizon (1.21.6+'s clouds): the opacity falls in a straight line with the
        // distance from the camera, gone at FogEnd (its cloud fog distance, set outright: no scale), no colour fog.
        // A storm's clouds stay solid at any distance (a storm shows from as far as its clouds are drawn), thinning
        // only over the last quarter of the range, and take the haze of the air between (toward the fog colour, by the
        // distance): a far storm front is dark grey, never black.
        float fade = mix(1.0 - clamp(length(camafyRel) / max(FogEnd, 1.0), 0.0, 1.0), 1.0, ground);
        float solid = min(1.0, fade * 4.0) * (1.0 - weatherFog);
        vec3 hazed = mix(color.rgb, FogColor.rgb, (1.0 - fade) * 0.6);
        fragColor = vec4(mix(color.rgb, hazed, storms.a), mix(color.a * fade, solid, storms.a) * planetClip);
        return;
    }
    fragColor = linear_fog(color, vertexDistance, FogStart * CamafyFogScale, FogEnd * CamafyFogScale, FogColor);
    fragColor.a *= planetClip;
}
