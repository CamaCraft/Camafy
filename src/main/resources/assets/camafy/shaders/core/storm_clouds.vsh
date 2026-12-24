#version 150

#moj_import <fog.glsl>

// Vanilla's position_tex_color_normal (the cloud shader) plus the fragment's place relative to the camera for
// Camafy's storm clouds.

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
uniform mat4 CamafyInvView;
uniform vec4 CamafyPlanetBelow;
uniform float CamafyPlanetGround;

out vec2 texCoord0;
out float vertexDistance;
out vec4 vertexColor;
out vec4 normal;
out vec3 camafyRel;
// where the cloud is drawn once it has bent round the planet below (camafyRel: where it lies, for the storms), and how far round
out vec3 camafyBent;
out float camafyTurn;

// VS Genesis' planet below drawn as the ground: past its edge the cloud layer bends down round the planet, tighter with the
// height (PlanetGround: 0 near the ground, flat, 1 high up). rel: from the camera, in the world's axes. turn: how far round
// the bend, 1 a quarter turn (straight down the planet's side). Backported Clouds 1.0.12's, carried in Camafy's copies (0.1.167).
vec3 planet_wrap(vec3 rel, vec4 planet, float ground, out float turn) {
    turn = 0.0;
    if (ground <= 0.0 || planet.w <= 0.0) {
        return rel;
    }
    float tight = min(300.0, planet.w * 0.25), off = min(40.0, planet.w * 0.03);
    float radius = tight / clamp(ground, 0.02, 1.0);
    vec2 d = rel.xz - planet.xz;
    float start = planet.w + off - tight;
    vec2 over = max(abs(d) - start, 0.0);
    vec2 angle = min(over / radius, 1.5707963);
    vec2 drop = radius * (1.0 - cos(angle)) + max(over - radius * 1.5707963, 0.0);
    d = sign(d) * (min(abs(d), start) + radius * sin(angle));
    turn = max(over.x, over.y) / (radius * 1.5707963);
    // the deeper of the two sides, not their sum: every side folds along a straight line and two meet in a sharp corner, as
    // the planet's do (added up, a corner sank twice as far and its outline was round)
    return vec3(planet.x + d.x, rel.y - max(drop.x, drop.y), planet.z + d.y);
}

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    camafyRel = (CamafyInvView * viewPos).xyz;
    camafyBent = planet_wrap(camafyRel, CamafyPlanetBelow, CamafyPlanetGround, camafyTurn);
    vec4 drawn = viewPos;
    if (CamafyPlanetGround > 0.0) {
        drawn.xyz += transpose(mat3(CamafyInvView)) * (camafyBent - camafyRel);
    }
    gl_Position = ProjMat * drawn;

    texCoord0 = UV0;
    vertexDistance = fog_distance(ModelViewMat, Position, FogShape);
    vertexColor = Color;
    normal = ProjMat * ModelViewMat * vec4(Normal, 0.0);
}
