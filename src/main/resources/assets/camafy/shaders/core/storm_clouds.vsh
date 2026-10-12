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

out vec2 texCoord0;
out float vertexDistance;
out vec4 vertexColor;
out vec4 normal;
out vec2 camafyRelXZ;
out float camafyDistance;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;

    texCoord0 = UV0;
    vertexDistance = fog_distance(ModelViewMat, Position, FogShape);
    vertexColor = Color;
    normal = ProjMat * ModelViewMat * vec4(Normal, 0.0);
    camafyRelXZ = (CamafyInvView * viewPos).xz;
    camafyDistance = length(viewPos.xyz);
}
