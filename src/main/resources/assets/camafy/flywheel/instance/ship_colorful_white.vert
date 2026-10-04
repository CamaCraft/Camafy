// camafy:instance/ship.vert for a Flywheel whose shaders are Colorful Lighting's (its vertex stage declares
// v_lightColor, which every instance shader has to write) when its colored light can't or shouldn't be read for ships:
// "no colored light" is written, and the fragment keeps the white light camafy:light/shipyard.glsl sampled. FlywheelShips
// picks this file when Colorful Lighting's sampler isn't the one camafy:instance/ship_colorful.vert was written for, or
// with -Dcamafy.instancedShipsColoredLight=false.
out vec3 camafy_shipPos;
out vec3 camafy_shipNormal;
flat out ivec3 camafy_shipCorner;

void flw_instanceVertex(in FlwInstance i) {
    camafy_shipPos = flw_vertexPos.xyz;
    camafy_shipNormal = flw_vertexNormal;
    camafy_shipCorner = i.corner;
    flw_vertexPos = i.pose * flw_vertexPos;
    flw_vertexNormal = mat3(transpose(inverse(i.pose))) * flw_vertexNormal;
    v_lightColor.data.lightColor = vec3(0.);
    v_lightColor.data.skyLight = 0.;
    v_lightColor.data.alpha = 0.;
}
