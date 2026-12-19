package dev.hyperion.iris.convert;

import dev.hyperion.iris.UnsupportedPackException;

import java.util.Map;

/**
 * Maps the attributes emitted by Iris's Sodium transformer to the raw values
 * loaded by Hyperion's mesh wrapper. These are not interchangeable vec4s:
 * integer attributes must retain their bits and unsigned-short attributes must
 * not be normalized.
 *
 * <p>Iris rewrites {@code at_tangent} to {@code irs_Tangent} and decodes it
 * from {@code iris_Normal.zw}; it is not a separate Sodium vertex field.
 * Likewise, {@code a_LightCoord} is not bound by Iris 1.8.8's Sodium program.
 * If either survives as a referenced input, conversion fails closed instead of
 * supplying a made-up value.</p>
 */
public final class AttributeMapping {
    private record Value(String expression, String type) {}

    private static final Map<String, Value> VALUES = Map.ofEntries(
            Map.entry("a_Position", new Value("nvd_raw_position", "uvec2")),
            Map.entry("a_TexCoord", new Value("nvd_raw_texcoord", "uvec2")),
            Map.entry("a_Color", new Value("nvd_in_color", "vec4")),
            Map.entry("a_LightAndData", new Value("nvd_raw_light", "uvec4")),
            Map.entry("iris_Normal", new Value("nvd_attr_iris_Normal", "vec4")),
            Map.entry("mc_Entity", new Value("nvd_attr_mc_Entity", "uint")),
            Map.entry("mc_midTexCoord", new Value("nvd_attr_mc_midTexCoord", "vec2")),
            Map.entry("at_midBlock", new Value("nvd_attr_at_midBlock", "vec4"))
    );

    /** @return the exact raw expression for a known attribute, or null. */
    public static String canonical(String attributeName) {
        Value value = VALUES.get(attributeName);
        return value == null ? null : value.expression();
    }

    /** Returns an assignment expression, rejecting unknown or unsafe conversions. */
    public static String assignment(String attributeName, String declaredType) {
        Value value = VALUES.get(attributeName);
        if (value == null) {
            throw new UnsupportedPackException("unknown vertex attribute '" + attributeName
                    + "' (" + declaredType + ")");
        }
        if (value.type().equals(declaredType)) {
            return value.expression();
        }

        String expression = value.expression();
        if (value.type().equals("vec4") && declaredType.equals("vec3")) {
            return "vec3(" + expression + ".xyz)";
        }
        if (value.type().equals("vec4") && declaredType.equals("vec2")) {
            return "vec2(" + expression + ".xy)";
        }
        if (value.type().equals("vec2") && declaredType.equals("vec4")) {
            return "vec4(" + expression + ", 0.0, 1.0)";
        }
        throw new UnsupportedPackException("vertex attribute '" + attributeName
                + "' has incompatible declared type " + declaredType
                + " (expected " + value.type() + ")");
    }

    private AttributeMapping() {}
}
