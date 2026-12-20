package dev.abdus.apps.shimmer.gl

import android.opengl.GLES30

/**
 * Draws the P3 blurred fill layer (REQ-EDIT-04).
 *
 * It is deliberately not the effect shader: the fill carries no duotone, grain or touch effect.
 * With a foreground clip it discards fragments under the foreground quad, so a crossfade blends
 * only "old composite" against "new composite" and never the new fill through the new image.
 */
class FillProgram {
    val program: Int
    val attribPosition: Int
    val attribTexCoords: Int
    private val uniformMvp: Int
    private val uniformTexture: Int
    private val uniformAlpha: Int
    private val uniformDim: Int
    private val uniformClipToQuad: Int
    private val uniformClipToQuad2: Int
    private val uniformClipToQuad3: Int
    private val uniformClipToQuad4: Int
    var samplingMode: Int = 0
    private val uniformSampling: Int
    private val uniformClipEnabled: Int

    init {
        val vertexShader = ShaderCompiler.compile(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = ShaderCompiler.compile(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = ShaderCompiler.linkProgram(vertexShader, fragmentShader)
        attribPosition = GLES30.glGetAttribLocation(program, "aPosition")
        attribTexCoords = GLES30.glGetAttribLocation(program, "aTexCoords")
        uniformSampling = GLES30.glGetUniformLocation(program, "uSamplingMode")
        uniformMvp = GLES30.glGetUniformLocation(program, "uMVPMatrix")
        uniformTexture = GLES30.glGetUniformLocation(program, "uTexture")
        uniformAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uniformDim = GLES30.glGetUniformLocation(program, "uDimAmount")
        uniformClipToQuad = GLES30.glGetUniformLocation(program, "uClipToQuad")
        uniformClipToQuad2 = GLES30.glGetUniformLocation(program, "uClipToQuad2")
        uniformClipToQuad3 = GLES30.glGetUniformLocation(program, "uClipToQuad3")
        uniformClipToQuad4 = GLES30.glGetUniformLocation(program, "uClipToQuad4")
        uniformClipEnabled = GLES30.glGetUniformLocation(program, "uClipEnabled")
    }

    /**
     * @param clipToQuad column-major 3×3 map from clip space to the foreground quad's [-1, 1]²,
     * or null to draw the whole fill.
     */
    fun draw(texture: Int, mvp: FloatArray, clipToQuad: FloatArray?, dimAmount: Float, alpha: Float, clipToQuad2: FloatArray? = null, clipToQuad3: FloatArray? = null, clipToQuad4: FloatArray? = null) {
        GLES30.glUseProgram(program)
        GLES30.glUniform1i(uniformSampling, samplingMode.coerceIn(0, 2))
        GLES30.glUniformMatrix4fv(uniformMvp, 1, false, mvp, 0)
        GLES30.glUniform1f(uniformAlpha, alpha)
        GLES30.glUniform1f(uniformDim, dimAmount)
        GLES30.glUniform1i(uniformClipEnabled, if (clipToQuad == null) 0 else if (clipToQuad4 != null) 4 else if (clipToQuad3 != null) 3 else if (clipToQuad2 != null) 2 else 1)
        if (clipToQuad != null) GLES30.glUniformMatrix3fv(uniformClipToQuad, 1, false, clipToQuad, 0)
        if (clipToQuad2 != null) GLES30.glUniformMatrix3fv(uniformClipToQuad2, 1, false, clipToQuad2, 0)
        if (clipToQuad3 != null) GLES30.glUniformMatrix3fv(uniformClipToQuad3, 1, false, clipToQuad3, 0)
        if (clipToQuad4 != null) GLES30.glUniformMatrix3fv(uniformClipToQuad4, 1, false, clipToQuad4, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glUniform1i(uniformTexture, 0)
        QuadMesh.draw(attribPosition, attribTexCoords)
    }

    fun release() {
        GLES30.glDeleteProgram(program)
    }

    companion object {
        private val VERTEX_SHADER = """
            #version 300 es
            uniform mat4 uMVPMatrix;
            in vec4 aPosition;
            in vec2 aTexCoords;
            out vec2 vTexCoords;
            out vec2 vClip;
            void main() {
                vTexCoords = aTexCoords;
                gl_Position = uMVPMatrix * aPosition;
                vClip = gl_Position.xy / gl_Position.w;
            }
        """.trimIndent()

        // The discard edge sits just inside the foreground, so the foreground always overdraws
        // the seam instead of leaving a one-pixel gap of clear colour between the layers.
        private val FRAGMENT_SHADER = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTexture;
            uniform float uAlpha;
            uniform float uDimAmount;
            uniform mat3 uClipToQuad;
            uniform mat3 uClipToQuad2;
            uniform mat3 uClipToQuad3;
            uniform mat3 uClipToQuad4;
            uniform int uClipEnabled;
            uniform int uSamplingMode;
            in vec2 vTexCoords;
            in vec2 vClip;
            out vec4 fragColor;
            void main() {
                vec2 uv = vTexCoords;
                if (uClipEnabled > 0) {
                    mat3 sampleMap = uClipToQuad;
                    vec2 q = (uClipToQuad * vec3(vClip, 1.0)).xy;
                    if (uClipEnabled >= 2) {
                        vec2 q2 = (uClipToQuad2 * vec3(vClip, 1.0)).xy;
                        if (max(abs(q2.x), abs(q2.y)) < 0.995) discard;
                        vec2 d1 = max(abs(q) - vec2(1.0), vec2(0.0));
                        vec2 d2 = max(abs(q2) - vec2(1.0), vec2(0.0));
                        if (dot(d2, d2) < dot(d1, d1)) { q = q2; sampleMap = uClipToQuad2; }
                    }
                    if (uClipEnabled >= 3) {
                        vec2 candidate = (uClipToQuad3 * vec3(vClip, 1.0)).xy;
                        if (max(abs(candidate.x), abs(candidate.y)) < 0.995) discard;
                        vec2 d1 = max(abs(q) - vec2(1.0), vec2(0.0));
                        vec2 d2 = max(abs(candidate) - vec2(1.0), vec2(0.0));
                        if (dot(d2, d2) < dot(d1, d1)) { q = candidate; sampleMap = uClipToQuad3; }
                    }
                    if (uClipEnabled >= 4) {
                        vec2 candidate = (uClipToQuad4 * vec3(vClip, 1.0)).xy;
                        if (max(abs(candidate.x), abs(candidate.y)) < 0.995) discard;
                        vec2 d1 = max(abs(q) - vec2(1.0), vec2(0.0));
                        vec2 d2 = max(abs(candidate) - vec2(1.0), vec2(0.0));
                        if (dot(d2, d2) < dot(d1, d1)) { q = candidate; sampleMap = uClipToQuad4; }
                    }
                    if (max(abs(q.x), abs(q.y)) < 0.995) discard;
                    // Same upright source as the foreground, clamped at its nearest edge.
                    // No reflected repeat or cover crop: outside pixels extend adjacent colours.
                    vec2 edgeUV = clamp(vec2(q.x * 0.5 + 0.5, 0.5 - q.y * 0.5), vec2(0.005), vec2(0.995));
                    vec2 extent = max(abs(sampleMap[0].xy) + abs(sampleMap[1].xy), vec2(0.001));
                    vec2 centered = q - sampleMap[2].xy;
                    vec2 fullUV = clamp(vec2(0.5 + centered.x / (2.0 * extent.x), 0.5 - centered.y / (2.0 * extent.y)), vec2(0.005), vec2(0.995));
                    if (uSamplingMode == 2) {
                        uv = fullUV; // One full-frame blurred copy, no repeating or crop.
                    } else if (uSamplingMode == 1) {
                        uv = fullUV;
                        if (q.y > 1.0) {
                            float t = clamp((q.y - 1.0) / max(extent.y + sampleMap[2].y - 1.0, 0.001), 0.0, 1.0);
                            uv.y = mix(0.5, 0.005, t);
                        } else if (q.y < -1.0) {
                            float t = clamp((-q.y - 1.0) / max(extent.y - sampleMap[2].y - 1.0, 0.001), 0.0, 1.0);
                            uv.y = mix(0.5, 0.995, t);
                        }
                    } else {
                        // Keep two-dimensional variation outside the edge: never stretch one column into a band.
                        float blend = 0.3 + 0.7 * smoothstep(0.0, 0.65, max(abs(q.x), abs(q.y)) - 1.0);
                        uv = mix(edgeUV, fullUV, blend);
                    }
                }
                vec3 color = texture(uTexture, uv).rgb * (1.0 - uDimAmount);
                fragColor = vec4(clamp(color, 0.0, 1.0), uAlpha);
            }
        """.trimIndent()
    }
}
