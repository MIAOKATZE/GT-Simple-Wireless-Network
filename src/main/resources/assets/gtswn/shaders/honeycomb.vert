#version 330 core
// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// Positions use the same local origin as the resident walls. Angelica supplies the live camera.
layout(location=0) in vec4 positionAge;
layout(location=1) in vec4 gridOrTint;
uniform mat4 angelica_ModelViewProjectionMatrix;
uniform mat4 angelica_ModelViewMatrix;
uniform mat4 angelica_LightmapTextureMatrix;
uniform int angelica_FogDistanceMode;
uniform int passIndex;
uniform float scale;
out vec4 shape;
out vec4 lightCoord;
out float fogDistance;
invariant gl_Position;

void main() {
    vec3 pos = positionAge.xyz;
    if (passIndex < 2) {
        shape = gridOrTint;
    } else {
        // Core VoxelGeometry numbers the corners with the X, Z and Y bits, in that order.
        vec3 corner = vec3(gl_VertexID & 1, (gl_VertexID >> 2) & 1, (gl_VertexID >> 1) & 1);
        pos += (2.0 * corner - 1.0) * scale;
        float age = positionAge.w;
        float fade = smoothstep(0.0, 8.0, age) * smoothstep(0.0, 8.0, gridOrTint.w - age);
        float alpha = fade * (passIndex == 2 ? 0.82 : 0.22) * 0.8;
        shape = floor(vec4(gridOrTint.rgb, alpha) * 255.0) / 255.0;
    }
    gl_Position = angelica_ModelViewProjectionMatrix * vec4(pos, 1.0);
    vec3 eye = (angelica_ModelViewMatrix * vec4(pos, 1.0)).xyz;
    fogDistance = angelica_FogDistanceMode == 0 ? length(eye)
        : angelica_FogDistanceMode == 1 ? eye.z : abs(eye.z);
    lightCoord = angelica_LightmapTextureMatrix * vec4(240.0, 240.0, 0.0, 1.0);
}
