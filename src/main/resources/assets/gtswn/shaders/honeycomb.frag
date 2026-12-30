#version 330 core
// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
uniform sampler2D surface;
uniform sampler2D lightmap;
uniform bool litByMap;
uniform int passIndex;
uniform float scale;
uniform int angelica_FogMode;
uniform vec4 angelica_FogParams;
uniform vec4 angelica_FogColor;
in vec4 shape;
in vec4 lightCoord;
in float fogDistance;
out vec4 fragColor;

void main() {
    vec4 color;
    if (passIndex < 2) {
        // One strip spans adjacent coplanar hexagons. Width varies from half to full and back.
        if (abs(shape.z) + abs(fract(shape.w) - 0.5) > 1.0) discard;
        color = texture(surface, shape.xy);
        color.a *= scale;
    } else {
        color = shape;
    }
    if (litByMap) color *= textureProj(lightmap, lightCoord);
    if (angelica_FogMode != 0) {
        vec4 p = angelica_FogParams;
        float d = fogDistance;
        float f = angelica_FogMode == 1 ? d * p.x + p.y
            : angelica_FogMode == 2 ? exp2(-d * p.z) : exp2(-(d * p.w) * (d * p.w));
        color.rgb = mix(angelica_FogColor.rgb, color.rgb, clamp(f, 0.0, 1.0));
    }
    fragColor = color;
}
