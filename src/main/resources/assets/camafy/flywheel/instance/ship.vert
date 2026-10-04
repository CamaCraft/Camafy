// Camafy's instanced ships (client.vs.instancing): one instance is one ship of a family, the model the family's blocks
// at positions relative to the lowest corner of the ship's box. The fragment shader (camafy:light/shipyard.glsl) lights
// the ship from its own shipyard cells: the position and normal in the model's space and the ship's corner go with it.
out vec3 camafy_shipPos;
out vec3 camafy_shipNormal;
flat out ivec3 camafy_shipCorner;

void flw_instanceVertex(in FlwInstance i) {
    camafy_shipPos = flw_vertexPos.xyz;
    camafy_shipNormal = flw_vertexNormal;
    camafy_shipCorner = i.corner;
    flw_vertexPos = i.pose * flw_vertexPos;
    flw_vertexNormal = mat3(transpose(inverse(i.pose))) * flw_vertexNormal;
}
