#version 150
#moj_import <fog.glsl>

// Embeddium's clouds shader (custom cloud fog by Balint, for Sodium) plus the fragment's place relative to the
// camera for Camafy's storm clouds.

in vec3 Position;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
uniform mat4 CamafyInvView;

out float vertexDistance;
out vec4 vertexColor;
out vec2 camafyRelXZ;
out float camafyDistance;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    vec4 pos = ModelViewMat * vec4(Position.x, 0.0, Position.z, 1.0);
    vertexDistance = length(pos.xyz);
    vertexColor = Color;
    camafyRelXZ = (CamafyInvView * viewPos).xz;
    camafyDistance = length(viewPos.xyz);
}
