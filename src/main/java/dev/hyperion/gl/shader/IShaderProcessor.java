package dev.hyperion.gl.shader;

public interface IShaderProcessor {
    String process(ShaderType type, String source);
}
