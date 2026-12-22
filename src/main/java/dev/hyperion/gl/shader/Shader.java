package dev.hyperion.gl.shader;

import dev.hyperion.gl.GlObject;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.EnumMap;
import java.util.Map;

import static org.lwjgl.opengl.GL20.glDeleteProgram;
import static org.lwjgl.opengl.GL20.glUseProgram;

public class Shader extends GlObject {
    private Shader(int program) {
        super(program);
    }

    public static Builder make(IShaderProcessor processor) {
        return new Builder(processor);
    }

    public static Builder make() {
        return new Builder((aa,source)->source);
    }

    public void bind() {
        glUseProgram(id);
    }

    public void delete() {
        super.free0();
        glDeleteProgram(id);
    }

    @Override
    public void free() {
        this.delete();
    }

    public static class Builder {
        private final Map<ShaderType, String> sources = new EnumMap<>(ShaderType.class);
        private final IShaderProcessor processor;
        private Builder(IShaderProcessor processor) {
            this.processor = processor;
        }
        public Builder addSource(ShaderType type, String source) {
            sources.put(type, processor.process(type, source));
            return this;
        }

        public Shader compile() {
            int program = GL20C.glCreateProgram();
            int[] shaders = new int[sources.size()];
            int shaderIndex = 0;
            try {
                for (var entry : sources.entrySet()) {
                    shaders[shaderIndex++] = createShader(entry.getKey(), entry.getValue());
                }

                for (int i : shaders) {
                    GL20C.glAttachShader(program, i);
                }
                GL20C.glLinkProgram(program);
                for (int i = 0; i < shaders.length; i++) {
                    GL20C.glDetachShader(program, shaders[i]);
                    GL20C.glDeleteShader(shaders[i]);
                    shaders[i] = 0;
                }
                printProgramLinkLog(program);
                verifyProgramLinked(program);
                return new Shader(program);
            } catch (RuntimeException | Error e) {
                for (int shader : shaders) {
                    if (shader != 0) {
                        try {
                            GL20C.glDeleteShader(shader);
                        } catch (RuntimeException | Error cleanupError) {
                            e.addSuppressed(cleanupError);
                        }
                    }
                }
                try {
                    GL20C.glDeleteProgram(program);
                } catch (RuntimeException | Error cleanupError) {
                    e.addSuppressed(cleanupError);
                }
                throw e;
            }
        }


        private static void printProgramLinkLog(int program) {
            String log = programInfoLog(program);

            if (!log.isEmpty()) {
                System.err.println(log);
            }
        }

        // LWJGL's String-returning info-log getters allocate exactly the
        // driver-reported length. Fetch into our own buffer with slack
        // instead: a driver that writes past its reported length (for
        // example the terminating NUL counted differently) would heap-
        // overflow an exact-size allocation.
        private static String shaderInfoLog(int shader) {
            int length = GL20C.glGetShaderi(shader, GL20C.GL_INFO_LOG_LENGTH);
            if (length <= 0) {
                return "";
            }
            ByteBuffer buffer = MemoryUtil.memAlloc(length + 64);
            try {
                GL20C.glGetShaderInfoLog(shader, (IntBuffer) null, buffer);
                return MemoryUtil.memASCII(buffer);
            } finally {
                MemoryUtil.memFree(buffer);
            }
        }

        private static String programInfoLog(int program) {
            int length = GL20C.glGetProgrami(program, GL20C.GL_INFO_LOG_LENGTH);
            if (length <= 0) {
                return "";
            }
            ByteBuffer buffer = MemoryUtil.memAlloc(length + 64);
            try {
                GL20C.glGetProgramInfoLog(program, (IntBuffer) null, buffer);
                return MemoryUtil.memASCII(buffer);
            } finally {
                MemoryUtil.memFree(buffer);
            }
        }

        private static void verifyProgramLinked(int program) {
            int result = GL20C.glGetProgrami(program, GL20C.GL_LINK_STATUS);

            if (result != GL20C.GL_TRUE) {
                throw new RuntimeException("Shader program linking failed, see log for details");
            }
        }

        private static int createShader(ShaderType type, String src) {
            int shader = GL20C.glCreateShader(type.gl);
            GL20C.glShaderSource(shader, src);
            GL20C.glCompileShader(shader);
            String log = shaderInfoLog(shader);

            if (!log.isEmpty()) {
                System.err.println(log);
            }

            int result = GL20C.glGetShaderi(shader, GL20C.GL_COMPILE_STATUS);

            if (result != GL20C.GL_TRUE) {
                GL20C.glDeleteShader(shader);

                throw new RuntimeException("Shader compilation failed, see log for details");
            }

            return shader;
        }
    }

}
