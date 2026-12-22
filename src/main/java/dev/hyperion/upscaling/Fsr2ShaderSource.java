package dev.hyperion.upscaling;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Assembles the bundled AMD FidelityFX FSR 2.2 GLSL compute shaders for
 * desktop OpenGL. The upstream sources use a {@code GL_GOOGLE_include_directive}
 * include graph and Vulkan-style {@code layout(set = ...)} qualifiers, neither
 * of which desktop GL accepts, so this loader runs a small C-preprocessor
 * subset over the resources: macro tracking for conditional inclusion,
 * recursive include inlining, and the few textual patches needed to match the
 * GL resource formats used by this port. The shader math itself is unmodified
 * upstream code.
 */
public final class Fsr2ShaderSource {
    private static final String RESOURCE_ROOT = "/assets/hyperion/shaders/upscaling/fsr2/";
    private static final String UPSCALING_ROOT = "/assets/hyperion/shaders/upscaling/";

    private Fsr2ShaderSource() {
    }

    public static String spd() {
        // SPD_NO_WAVE_OPERATIONS selects upstream's shared-memory reduction
        // paths and drops the GL_KHR_shader_subgroup_quad requirement.
        // Subgroup quad shuffles are the one exotic driver feature this
        // pass chain uses (desktop GL under Minecraft's 3.2 context);
        // the luminance pyramid does not need them.
        return assemble("ffx_fsr2_compute_luminance_pyramid_pass.glsl",
                Map.of("SPD_NO_WAVE_OPERATIONS", "1"));
    }

    public static String reconstruct() {
        // 16x16 workgroups (no shared memory or barriers in this pass);
        // HYPERION_FSR2_SKIP_LOCK_LUMA drops the lock-input-luma compute,
        // whose only consumer is the (skipped) lock pass.
        return assemble("ffx_fsr2_reconstruct_previous_depth_pass.glsl",
                Map.of("FFX_FSR2_OPTION_LOW_RESOLUTION_MOTION_VECTORS", "1",
                        "FFX_FSR2_OPTION_JITTERED_MOTION_VECTORS", "1",
                        "FFX_FSR2_THREAD_GROUP_WIDTH", "16",
                        "FFX_FSR2_THREAD_GROUP_HEIGHT", "16",
                        "HYPERION_FSR2_SKIP_LOCK_LUMA", "1"));
    }

    public static String depthClip() {
        // HYPERION_FSR2_ZERO_REACTIVE_MASKS: the host binds 1x1 zero
        // textures for both masks, so the 3x3 similarity loop in
        // PreProcessReactiveMasks is provably dead.
        return assemble("ffx_fsr2_depth_clip_pass.glsl",
                Map.of("FFX_FSR2_OPTION_JITTERED_MOTION_VECTORS", "1",
                        "FFX_FSR2_THREAD_GROUP_WIDTH", "16",
                        "FFX_FSR2_THREAD_GROUP_HEIGHT", "16",
                        "HYPERION_FSR2_ZERO_REACTIVE_MASKS", "1"));
    }

    public static String lock() {
        return assemble("ffx_fsr2_lock_pass.glsl", Map.of());
    }

    public static String accumulate() {
        // Motion vectors are generated at render resolution and consumed in
        // dilated form; the sharpen variant writes the internal upscaled
        // color that RCAS then converts into the final output.
        // Hot-path choices: approximate Lanczos for history reprojection
        // (the reference form evaluates two sin() per weight, 20 weights
        // per pixel; the approximate form used by the upsampler is a
        // polynomial and keeps the same deringing clamp), 16x8 workgroups
        // (register-heavy pass, no shared memory), and the no-locks fast
        // path: the lock pass never runs, so no new locks are ever issued
        // and the lock-status/shading-change machinery is dead - with SPD
        // also skipped its mip input would be stale besides.
        return assemble("ffx_fsr2_accumulate_pass.glsl",
                Map.of("FFX_FSR2_OPTION_LOW_RESOLUTION_MOTION_VECTORS", "1",
                        "FFX_FSR2_OPTION_JITTERED_MOTION_VECTORS", "1",
                        "FFX_FSR2_OPTION_APPLY_SHARPENING", "1",
                        "FFX_FSR2_OPTION_REPROJECT_USE_LANCZOS_TYPE", "2",
                        "FFX_FSR2_THREAD_GROUP_WIDTH", "16",
                        "FFX_FSR2_THREAD_GROUP_HEIGHT", "8",
                        "HYPERION_FSR2_NO_LOCKS", "1"));
    }

    public static String rcas() {
        return assemble("ffx_fsr2_rcas_pass.glsl", Map.of());
    }

    /** Fullscreen triangle vertex shader shared with the FSR1 pass. */
    public static String fullscreenVertex() {
        return read(UPSCALING_ROOT + "fullscreen.vert");
    }

    /** 1:1 copy of the FSR2 output texture into the bound native target. */
    public static String copyFragment() {
        return """
                #version 400 core
                uniform sampler2D hyperionInput;
                out vec4 hyperionOutColor;
                void main() {
                    hyperionOutColor = texelFetch(hyperionInput, ivec2(gl_FragCoord.xy), 0);
                }
                """;
    }

    /**
     * Camera-reprojection motion vectors. For every render-resolution pixel,
     * the depth texel is unprojected with the current frame's inverse
     * view-projection and reprojected with the previous frame's
     * view-projection; the difference (in pixels) is the motion vector FSR2
     * expects. Both matrices are the actually rendered (jittered) ones, so the
     * vectors describe true displacement between the jittered images. FSR2
     * expects unjittered-space vectors, so the passes are compiled with
     * FFX_FSR2_OPTION_JITTERED_MOTION_VECTORS and the host packs the upstream
     * cancellation term (prevJitter - curJitter) / renderSize, which the
     * callbacks subtract from the loaded MV. Displacement is stored in
     * texel-index space (row 0 = GL texel row 0), which is the space the
     * FSR2 wrappers sample in; no component is negated.
     * Object motion (entities, the held item) is not represented, which is the
     * documented prototype limitation of this FSR2 integration.
     */
    public static String motionReprojectionCompute() {
        return """
                #version 430
                layout(local_size_x = 16, local_size_y = 16) in;
                layout(binding = 0) uniform sampler2D depthSource;
                layout(rg32f, binding = 1) uniform writeonly image2D motionOut;
                layout(std140, binding = 2) uniform motionBlock {
                    mat4 previousViewProjection;
                    mat4 inverseCurrentViewProjection;
                    uvec2 renderSize;
                };
                void main() {
                    uvec2 pos = gl_GlobalInvocationID.xy;
                    if (pos.x >= renderSize.x || pos.y >= renderSize.y) {
                        return;
                    }
                    float depth = texelFetch(depthSource, ivec2(pos), 0).r;
                    vec2 ndc = vec2(float(pos.x) + 0.5, float(pos.y) + 0.5) * 2.0 / vec2(renderSize) - 1.0;
                    vec4 clip = inverseCurrentViewProjection * vec4(ndc, depth * 2.0 - 1.0, 1.0);
                    vec3 world = clip.xyz / clip.w;
                    vec4 prevClip = previousViewProjection * vec4(world, 1.0);
                    vec2 prevNdc = prevClip.xy / prevClip.w;
                    vec2 prevPos = (prevNdc * 0.5 + 0.5) * vec2(renderSize);
                    vec2 motion = prevPos - (vec2(pos) + 0.5);
                    if (prevClip.w <= 0.0 || !(abs(motion.x) < 1e30) || !(abs(motion.y) < 1e30)) {
                        motion = vec2(0.0);
                    }
                    // Texel-index displacement (see above): stored as-is.
                    imageStore(motionOut, ivec2(pos), vec4(motion, 0.0, 0.0));
                }
                """;
    }

    private static String assemble(String entryFile, Map<String, String> extraDefines) {
        Preprocessor preprocessor = new Preprocessor(extraDefines);
        StringBuilder out = new StringBuilder(192 * 1024);
        preprocessor.process(entryFile, out);
        String text = postprocess(out.toString());
        if (LEFTOVER_INCLUDE.matcher(text).find()) {
            throw new IllegalStateException("Unresolved include in FSR2 shader " + entryFile);
        }
        return injectDefines(text, extraDefines);
    }

    /**
     * Emits the preprocessor-tracked extra defines as GLSL-visible
     * {@code #define} directives. The Java preprocessor only evaluates
     * {@code #if} conditions; code lines that reference a define inside a
     * macro expansion (thread-group sizes in FFX_FSR2_NUM_THREADS, the
     * Lanczos type selector fed to FFX_FSR2_GET_LANCZOS_SAMPLER1D) are
     * passed through verbatim, so the GLSL compiler needs the definition
     * too. Directives go right after the {@code #version} line and any
     * hoisted {@code #extension} lines, before first use.
     */
    private static String injectDefines(String text, Map<String, String> defines) {
        if (defines.isEmpty()) {
            return text;
        }
        StringBuilder injection = new StringBuilder();
        for (Map.Entry<String, String> define : defines.entrySet()) {
            injection.append("#define ").append(define.getKey()).append(' ')
                    .append(define.getValue()).append('\n');
        }
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder(text.length() + injection.length());
        boolean versionSeen = false;
        boolean injected = false;
        for (String line : lines) {
            String trimmed = line.strip();
            if (versionSeen && !injected && !trimmed.startsWith("#extension")) {
                out.append(injection);
                injected = true;
            }
            out.append(line).append('\n');
            if (!versionSeen && trimmed.startsWith("#version")) {
                versionSeen = true;
            }
        }
        if (!injected) {
            out.append(injection);
        }
        return out.toString();
    }

    private static final Pattern LEFTOVER_INCLUDE = Pattern.compile("(?m)^\\s*#\\s*include\\b");

    private static String postprocess(String text) {
        // Minecraft runs a 3.2 core context; upstream declares GLSL 450,
        // which desktop drivers accept only through leniency paths (the
        // 1.6.13-1.6.15 native crashes and the later heap corruption all
        // sit on this path). Everything FSR2 uses - compute dispatch,
        // image load/store/atomics, bitfield ops - is core in GLSL 430,
        // so assemble at 430 instead.
        text = VERSION_450.matcher(text).replaceFirst("#version 430");
        // The upstream resource table stores dilated depth as R32F and the
        // prepared input color as RGBA16F, while the GLSL image declarations
        // say r16f/rgba16. Desktop GL requires the layout qualifier to match
        // the texture internal format, so rewrite those three declarations.
        text = text.replace("FSR2_BIND_UAV_DILATED_DEPTH, r16f",
                "FSR2_BIND_UAV_DILATED_DEPTH, r32f");
        text = text.replace("FSR2_BIND_UAV_PREPARED_INPUT_COLOR, rgba16)",
                "FSR2_BIND_UAV_PREPARED_INPUT_COLOR, rgba16f)");
        // Vulkan descriptor-set qualifiers have no OpenGL meaning.
        text = SET_QUALIFIER.matcher(text).replaceAll("layout($1");
        // The upscaled-output image is declared without a format ("app
        // controlled"); pin it to the RGBA16F texture this port binds.
        // (Matching the upstream comment textually would never fire:
        // block comments have already been stripped at this point.)
        text = UPSCALED_OUTPUT_DECLARATION.matcher(text).replaceAll("$1, rgba16f)$2");
        // AMD's masked-insert helper overloads the GLSL builtin of the same
        // name. NVIDIA resolves the builtin 4-argument call inside
        // bitfieldInsertMask to the user overload and rejects it (C1104:
        // "too many parameters"), so rename the helper; it has no callers.
        text = text.replace("FfxUInt32 bitfieldInsert(FfxUInt32 src, FfxUInt32 ins, FfxUInt32 mask)",
                "FfxUInt32 ffxBitfieldInsert(FfxUInt32 src, FfxUInt32 ins, FfxUInt32 mask)");
        // Same clash for the extract helper: its body calls the builtin
        // 3-argument bitfieldExtract, which NVIDIA resolves to the helper
        // itself (C5005 "recursive call") and refuses to link. Rename the
        // helper and its callers (they pass uint offsets, which do not
        // implicitly convert to the builtin's int parameters); the helper
        // body keeps calling the builtin with explicit int casts.
        text = text.replace("return bitfieldExtract(src, FfxInt32(off), FfxInt32(bits));",
                "return ffxBuiltinBitfieldExtract(src, FfxInt32(off), FfxInt32(bits));");
        text = text.replace("bitfieldExtract(", "ffxBitfieldExtract(");
        text = text.replace("ffxBuiltinBitfieldExtract(", "bitfieldExtract(");
        // Separate texture/sampler types (uniform texture2D + a bare
        // `uniform sampler`) are Vulkan-style GLSL that strict desktop GL
        // compilers reject in this context (NVIDIA failed the declaration
        // outright). Rewrite SRVs to combined sampler2D/usampler2D and
        // drop the sampler-object constructor calls: every upstream
        // textureLod samples through s_LinearClamp (s_PointClamp is never
        // used) and texelFetch ignores sampler state, so Fsr2Pass binds
        // the linear sampler object to every SRV unit instead.
        text = BARE_SAMPLER_DECLARATION.matcher(text).replaceAll("");
        text = TEXTURE_DECLARATION.matcher(text).replaceAll("$1sampler2D");
        text = UTEXTURE_DECLARATION.matcher(text).replaceAll("$1usampler2D");
        text = SAMPLER_CONSTRUCTOR.matcher(text).replaceAll("$1");
        return hoistExtensions(text);
    }

    /**
     * Moves every {@code #extension} directive directly below the
     * {@code #version} line. The SPD header declares its subgroup extension
     * in the middle of the include graph, which strict GLSL compilers reject
     * (extensions must precede all non-preprocessor tokens).
     */
    private static String hoistExtensions(String text) {
        List<String> extensions = new ArrayList<>();
        StringBuilder body = new StringBuilder(text.length());
        for (String line : text.split("\\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith("#extension")) {
                // Samplerless texture functions are core in GLSL 450, and
                // every image declaration carries an explicit format after
                // postprocess(), so the load-formatted extension is not
                // needed either. NVIDIA's compiler rejects enabling
                // GL_EXT_samplerless_texture_functions outright (C0202),
                // which used to abort every FSR2 shader compile there.
                if (trimmed.contains("GL_EXT_samplerless_texture_functions")
                        || trimmed.contains("GL_EXT_shader_image_load_formatted")) {
                    continue;
                }
                if (!extensions.contains(trimmed)) {
                    extensions.add(trimmed);
                }
                continue;
            }
            body.append(line).append('\n');
        }
        if (extensions.isEmpty()) {
            // Every extension was filtered out above; return the stripped
            // body rather than the original text (which still contains
            // the removed directives at their original positions).
            return body.toString();
        }
        String[] lines = body.toString().split("\n", -1);
        int versionIndex = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].strip().startsWith("#version")) {
                versionIndex = i;
                break;
            }
        }
        if (versionIndex < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 64);
        for (int i = 0; i < lines.length; i++) {
            out.append(lines[i]).append('\n');
            if (i == versionIndex) {
                for (String extension : extensions) {
                    out.append(extension).append('\n');
                }
            }
        }
        return out.toString();
    }

    private static final Pattern SET_QUALIFIER =
            Pattern.compile("layout\\s*\\(([^()]*?)set\\s*=\\s*\\d+\\s*,\\s*");

    private static final Pattern VERSION_450 =
            Pattern.compile("(?m)^#version 450\\b");

    private static final Pattern UPSCALED_OUTPUT_DECLARATION =
            Pattern.compile("(FSR2_BIND_UAV_UPSCALED_OUTPUT)\\s*\\)(\\s*writeonly)");

    private static final Pattern BARE_SAMPLER_DECLARATION = Pattern.compile(
            "(?m)^[^\\n]*uniform\\s+sampler\\s+s_(?:Point|Linear)Clamp;[^\\n]*(?:\\n|$)");

    private static final Pattern TEXTURE_DECLARATION = Pattern.compile("(uniform\\s+)texture2D\\b");

    private static final Pattern UTEXTURE_DECLARATION = Pattern.compile("(uniform\\s+)utexture2D\\b");

    private static final Pattern SAMPLER_CONSTRUCTOR = Pattern.compile(
            "sampler2D\\(\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*,\\s*s_(?:Linear|Point)Clamp\\s*\\)");

    private static String read(String path) {
        try (InputStream stream = Fsr2ShaderSource.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing FSR2 shader resource: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read FSR2 shader resource: " + path, e);
        }
    }

    /** Small C-preprocessor subset sufficient for the AMD include graph. */
    private static final class Preprocessor {
        private static final Pattern DIRECTIVE = Pattern.compile(
                "#\\s*(ifdef|ifndef|if|elif|else|endif|define|undef|include|extension|pragma|error|version|line)\\b(.*)");
        private static final Pattern INCLUDE_FILE = Pattern.compile("\"([^\"]+)\"");

        private final Map<String, String> objectDefines = new HashMap<>();
        private final Set<String> functionDefines = new HashSet<>();
        private final Set<String> includedFiles = new HashSet<>();

        Preprocessor(Map<String, String> extraDefines) {
            objectDefines.put("FFX_GPU", "1");
            objectDefines.put("FFX_GLSL", "1");
            objectDefines.putAll(extraDefines);
        }

        void process(String file, StringBuilder out) {
            if (!includedFiles.add(file)) {
                return;
            }
            String text = stripBlockComments(read(RESOURCE_ROOT + file));
            Deque<Frame> stack = new ArrayDeque<>();
            for (String rawLine : text.split("\n", -1)) {
                String trimmed = rawLine.strip();
                if (!trimmed.startsWith("#")) {
                    if (isActive(stack)) {
                        out.append(rawLine).append('\n');
                    }
                    continue;
                }
                String line = stripLineComment(trimmed);
                Matcher matcher = DIRECTIVE.matcher(line);
                if (!matcher.matches()) {
                    if (isActive(stack)) {
                        out.append(rawLine).append('\n');
                    }
                    continue;
                }
                String keyword = matcher.group(1);
                String rest = matcher.group(2).strip();
                switch (keyword) {
                    case "ifdef" -> {
                        boolean parent = isActive(stack);
                        boolean cond = parent && isDefined(firstToken(rest));
                        stack.push(new Frame(parent, cond, cond));
                    }
                    case "ifndef" -> {
                        boolean parent = isActive(stack);
                        boolean cond = parent && !isDefined(firstToken(rest));
                        stack.push(new Frame(parent, cond, cond));
                    }
                    case "if" -> {
                        boolean parent = isActive(stack);
                        boolean cond = parent && evaluate(rest) != 0;
                        stack.push(new Frame(parent, cond, cond));
                    }
                    case "elif" -> {
                        Frame frame = requireFrame(stack, file, keyword);
                        boolean cond = !frame.taken && frame.parentActive && evaluate(rest) != 0;
                        stack.pop();
                        stack.push(new Frame(frame.parentActive, cond, frame.taken || cond));
                    }
                    case "else" -> {
                        Frame frame = requireFrame(stack, file, keyword);
                        stack.pop();
                        stack.push(new Frame(frame.parentActive, frame.parentActive && !frame.taken, true));
                    }
                    case "endif" -> {
                        requireFrame(stack, file, keyword);
                        stack.pop();
                    }
                    case "define" -> {
                        if (isActive(stack)) {
                            define(rest);
                            // The GLSL compiler expands macros itself; emitting
                            // the directive keeps it in sync with the tracking
                            // above (code lines are never expanded here).
                            out.append(rawLine).append('\n');
                        }
                    }
                    case "undef" -> {
                        if (isActive(stack)) {
                            String name = firstToken(rest);
                            objectDefines.remove(name);
                            functionDefines.remove(name);
                            out.append(rawLine).append('\n');
                        }
                    }
                    case "include" -> {
                        if (isActive(stack)) {
                            Matcher includeMatcher = INCLUDE_FILE.matcher(rest);
                            if (!includeMatcher.find()) {
                                throw new IllegalStateException("Unsupported include in " + file + ": " + line);
                            }
                            process(includeMatcher.group(1), out);
                        }
                    }
                    case "extension" -> {
                        if (isActive(stack) && !line.contains("GL_GOOGLE_include_directive")) {
                            out.append(rawLine).append('\n');
                        }
                    }
                    case "pragma" -> {
                        // HLSL diagnostic pragmas in the shared headers are
                        // meaningless (and not portable) in GLSL.
                        if (isActive(stack) && !line.contains("warning")) {
                            out.append(rawLine).append('\n');
                        }
                    }
                    case "version", "line" -> {
                        if (isActive(stack)) {
                            out.append(rawLine).append('\n');
                        }
                    }
                    case "error" -> {
                        if (isActive(stack)) {
                            throw new IllegalStateException("FSR2 shader " + file + " has #error: " + rest);
                        }
                    }
                    default -> {
                        if (isActive(stack)) {
                            out.append(rawLine).append('\n');
                        }
                    }
                }
            }
            if (!stack.isEmpty()) {
                throw new IllegalStateException("Unterminated conditional in FSR2 shader " + file);
            }
        }

        private record Frame(boolean parentActive, boolean active, boolean taken) {
        }

        private static Frame requireFrame(Deque<Frame> stack, String file, String keyword) {
            Frame frame = stack.peek();
            if (frame == null) {
                throw new IllegalStateException(file + ": #" + keyword + " without #if");
            }
            return frame;
        }

        private static boolean isActive(Deque<Frame> stack) {
            for (Frame frame : stack) {
                if (!frame.active) {
                    return false;
                }
            }
            return true;
        }

        private boolean isDefined(String name) {
            return objectDefines.containsKey(name) || functionDefines.contains(name);
        }

        private void define(String rest) {
            String name = firstToken(rest);
            if (name.isEmpty()) {
                return;
            }
            // A '(' immediately after the name means a function-like macro.
            boolean functionLike = rest.length() > name.length() && rest.charAt(name.length()) == '(';
            if (functionLike) {
                functionDefines.add(name);
                objectDefines.remove(name);
            } else {
                String value = rest.substring(name.length()).strip();
                objectDefines.put(name, value.isEmpty() ? "1" : value);
                functionDefines.remove(name);
            }
        }

        private static String firstToken(String rest) {
            int end = 0;
            while (end < rest.length() && (Character.isLetterOrDigit(rest.charAt(end)) || rest.charAt(end) == '_')) {
                end++;
            }
            return rest.substring(0, end);
        }

        private static String stripBlockComments(String text) {
            StringBuilder result = new StringBuilder(text.length());
            int i = 0;
            while (i < text.length()) {
                if (i + 1 < text.length() && text.charAt(i) == '/' && text.charAt(i + 1) == '*') {
                    int end = text.indexOf("*/", i + 2);
                    if (end < 0) {
                        break;
                    }
                    for (int j = i; j < end + 2; j++) {
                        result.append(text.charAt(j) == '\n' ? '\n' : ' ');
                    }
                    i = end + 2;
                } else {
                    result.append(text.charAt(i));
                    i++;
                }
            }
            return result.toString();
        }

        private static String stripLineComment(String line) {
            int comment = line.indexOf("//");
            return comment >= 0 ? line.substring(0, comment) : line;
        }

        // --- #if expression evaluation (C integer semantics) ---

        private long evaluate(String expression) {
            return new ExpressionParser(tokenize(expression), this, 0).parse();
        }

        private enum TokenType {
            NUMBER, IDENTIFIER, DEFINED, OPERATOR, LEFT_PAREN, RIGHT_PAREN, END
        }

        private record Token(TokenType type, String text, long number) {
        }

        private static List<Token> tokenize(String expression) {
            List<Token> tokens = new ArrayList<>();
            int i = 0;
            while (i < expression.length()) {
                char c = expression.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                } else if (Character.isDigit(c)) {
                    int start = i;
                    if (c == '0' && i + 1 < expression.length()
                            && (expression.charAt(i + 1) == 'x' || expression.charAt(i + 1) == 'X')) {
                        i += 2;
                        int digitsStart = i;
                        while (i < expression.length() && isHexDigit(expression.charAt(i))) {
                            i++;
                        }
                        tokens.add(new Token(TokenType.NUMBER, expression.substring(start, i),
                                Long.parseLong(expression.substring(digitsStart, i), 16)));
                    } else {
                        while (i < expression.length() && Character.isDigit(expression.charAt(i))) {
                            i++;
                        }
                        tokens.add(new Token(TokenType.NUMBER, expression.substring(start, i),
                                Long.parseLong(expression.substring(start, i))));
                    }
                    // Integer suffixes (u/l) do not affect #if truthiness.
                    while (i < expression.length() && "uUlL".indexOf(expression.charAt(i)) >= 0) {
                        i++;
                    }
                } else if (Character.isLetter(c) || c == '_') {
                    int start = i;
                    while (i < expression.length()
                            && (Character.isLetterOrDigit(expression.charAt(i)) || expression.charAt(i) == '_')) {
                        i++;
                    }
                    String word = expression.substring(start, i);
                    tokens.add(new Token(word.equals("defined") ? TokenType.DEFINED : TokenType.IDENTIFIER,
                            word, 0));
                } else if (c == '(') {
                    tokens.add(new Token(TokenType.LEFT_PAREN, "(", 0));
                    i++;
                } else if (c == ')') {
                    tokens.add(new Token(TokenType.RIGHT_PAREN, ")", 0));
                    i++;
                } else {
                    String two = i + 1 < expression.length() ? expression.substring(i, i + 2) : "";
                    if (List.of("&&", "||", "<=", ">=", "==", "!=", "<<", ">>").contains(two)) {
                        tokens.add(new Token(TokenType.OPERATOR, two, 0));
                        i += 2;
                    } else if ("!~+-*/%<>&^|?:".indexOf(c) >= 0) {
                        tokens.add(new Token(TokenType.OPERATOR, String.valueOf(c), 0));
                        i++;
                    } else {
                        throw new IllegalStateException("Unsupported character in #if expression: " + expression);
                    }
                }
            }
            tokens.add(new Token(TokenType.END, "", 0));
            return tokens;
        }

        private static boolean isHexDigit(char c) {
            return Character.isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
        }

        private static final class ExpressionParser {
            private final List<Token> tokens;
            private final Preprocessor preprocessor;
            private final int macroDepth;
            private int pos;

            ExpressionParser(List<Token> tokens, Preprocessor preprocessor, int macroDepth) {
                this.tokens = tokens;
                this.preprocessor = preprocessor;
                this.macroDepth = macroDepth;
            }

            long parse() {
                long value = parseConditional();
                if (peek().type != TokenType.END) {
                    throw new IllegalStateException("Trailing tokens in #if expression");
                }
                return value;
            }

            private long parseConditional() {
                long condition = parseBinary(1);
                if (consumeOperator("?")) {
                    long whenTrue = parseConditional();
                    expectOperator(":");
                    long whenFalse = parseConditional();
                    return condition != 0 ? whenTrue : whenFalse;
                }
                return condition;
            }

            private long parseBinary(int minPrecedence) {
                long left = parseUnary();
                while (peek().type == TokenType.OPERATOR) {
                    String op = peek().text;
                    int precedence = precedence(op);
                    if (precedence < minPrecedence) {
                        break;
                    }
                    pos++;
                    long right = parseBinary(precedence + 1);
                    left = apply(op, left, right);
                }
                return left;
            }

            private long parseUnary() {
                if (peek().type == TokenType.DEFINED) {
                    pos++;
                    String name;
                    if (peek().type == TokenType.LEFT_PAREN) {
                        pos++;
                        name = expectIdentifier();
                        expectRightParen();
                    } else {
                        name = expectIdentifier();
                    }
                    return preprocessor.isDefined(name) ? 1 : 0;
                }
                if (peek().type == TokenType.OPERATOR) {
                    String op = peek().text;
                    if (op.equals("!") || op.equals("~") || op.equals("-") || op.equals("+")) {
                        pos++;
                        long value = parseUnary();
                        return switch (op) {
                            case "!" -> value == 0 ? 1 : 0;
                            case "~" -> ~value;
                            case "-" -> -value;
                            default -> value;
                        };
                    }
                }
                return parsePrimary();
            }

            private long parsePrimary() {
                Token token = tokens.get(pos++);
                return switch (token.type) {
                    case NUMBER -> token.number;
                    case LEFT_PAREN -> {
                        long value = parseConditional();
                        expectRightParen();
                        yield value;
                    }
                    case IDENTIFIER -> expandMacro(token.text);
                    default -> throw new IllegalStateException(
                            "Unexpected token in #if expression: " + token.text);
                };
            }

            private long expandMacro(String name) {
                if (macroDepth > 32 || preprocessor.functionDefines.contains(name)) {
                    return 0;
                }
                String replacement = preprocessor.objectDefines.get(name);
                if (replacement == null) {
                    return 0;
                }
                String trimmed = replacement.strip();
                if (trimmed.isEmpty()) {
                    return 1;
                }
                try {
                    return new ExpressionParser(tokenize(trimmed), preprocessor, macroDepth + 1).parse();
                } catch (RuntimeException e) {
                    return 0;
                }
            }

            private Token peek() {
                return tokens.get(Math.min(pos, tokens.size() - 1));
            }

            private boolean consumeOperator(String op) {
                if (peek().type == TokenType.OPERATOR && peek().text.equals(op)) {
                    pos++;
                    return true;
                }
                return false;
            }

            private void expectOperator(String op) {
                if (!consumeOperator(op)) {
                    throw new IllegalStateException("Expected '" + op + "' in #if expression");
                }
            }

            private String expectIdentifier() {
                Token token = tokens.get(pos++);
                if (token.type != TokenType.IDENTIFIER) {
                    throw new IllegalStateException("Expected identifier in #if expression");
                }
                return token.text;
            }

            private void expectRightParen() {
                Token token = tokens.get(pos++);
                if (token.type != TokenType.RIGHT_PAREN) {
                    throw new IllegalStateException("Expected ')' in #if expression");
                }
            }

            private static int precedence(String op) {
                return switch (op) {
                    case "||" -> 1;
                    case "&&" -> 2;
                    case "|" -> 3;
                    case "^" -> 4;
                    case "&" -> 5;
                    case "==", "!=" -> 6;
                    case "<", "<=", ">", ">=" -> 7;
                    case "<<", ">>" -> 8;
                    case "+", "-" -> 9;
                    case "*", "/", "%" -> 10;
                    default -> -1;
                };
            }

            private static long apply(String op, long left, long right) {
                return switch (op) {
                    case "*" -> left * right;
                    case "/" -> right == 0 ? 0 : left / right;
                    case "%" -> right == 0 ? 0 : left % right;
                    case "+" -> left + right;
                    case "-" -> left - right;
                    case "<<" -> left << right;
                    case ">>" -> left >> right;
                    case "<" -> left < right ? 1 : 0;
                    case "<=" -> left <= right ? 1 : 0;
                    case ">" -> left > right ? 1 : 0;
                    case ">=" -> left >= right ? 1 : 0;
                    case "==" -> left == right ? 1 : 0;
                    case "!=" -> left != right ? 1 : 0;
                    case "&" -> left & right;
                    case "^" -> left ^ right;
                    case "|" -> left | right;
                    case "&&" -> (left != 0 && right != 0) ? 1 : 0;
                    case "||" -> (left != 0 || right != 0) ? 1 : 0;
                    default -> throw new IllegalStateException("Unsupported #if operator: " + op);
                };
            }
        }
    }
}
