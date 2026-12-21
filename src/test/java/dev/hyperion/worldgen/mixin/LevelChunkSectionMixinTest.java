package dev.hyperion.worldgen.mixin;

import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LevelChunkSectionMixinTest {
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String FINAL = "Lorg/spongepowered/asm/mixin/Final;";
    private static final String MUTABLE = "Lorg/spongepowered/asm/mixin/Mutable;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";

    @Test
    void finalBiomeContainerIsMarkedMutableForTheOverwriteWrite() throws IOException {
        ClassNode mixin = readMixinClass();
        FieldNode biomes = mixin.fields.stream()
                .filter(field -> field.name.equals("biomes"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing LevelChunkSection.biomes shadow"));

        assertTrue(hasAnnotation(biomes.visibleAnnotations, biomes.invisibleAnnotations, SHADOW),
                "biomes must remain a shadow");
        assertTrue(hasAnnotation(biomes.visibleAnnotations, biomes.invisibleAnnotations, FINAL),
                "the vanilla field is final");
        assertTrue(hasAnnotation(biomes.visibleAnnotations, biomes.invisibleAnnotations, MUTABLE),
                "Mixin must allow the overwrite to replace the final biome container");

        MethodNode overwrite = mixin.methods.stream()
                .filter(method -> method.name.equals("fillBiomesFromNoise"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing fillBiomesFromNoise overwrite"));
        assertTrue(hasAnnotation(overwrite.visibleAnnotations, overwrite.invisibleAnnotations, OVERWRITE),
                "the existing public fillBiomesFromNoise overwrite must be preserved");
        String fillDescriptor = Type.getMethodDescriptor(Type.VOID_TYPE,
                Type.getType(BiomeResolver.class), Type.getType(Climate.Sampler.class),
                Type.INT_TYPE, Type.INT_TYPE, Type.INT_TYPE);
        assertEquals(fillDescriptor, overwrite.desc, "public fillBiomesFromNoise signature must remain compatible");
        assertTrue((overwrite.access & Opcodes.ACC_PUBLIC) != 0, "fillBiomesFromNoise must remain public");
        assertTrue(overwrite.instructions.iterator().hasNext(), "overwrite bytecode must exist");
        boolean writesBiomeField = false;
        for (var instruction : overwrite.instructions) {
            if (instruction.getOpcode() == Opcodes.PUTFIELD && instruction instanceof FieldInsnNode field
                    && field.owner.equals(mixin.name) && field.name.equals("biomes")) {
                writesBiomeField = true;
                break;
            }
        }
        assertTrue(writesBiomeField, "the overwrite must still install the rebuilt biome container");
    }

    private static ClassNode readMixinClass() throws IOException {
        String resource = "/" + Type.getInternalName(LevelChunkSectionMixin.class) + ".class";
        try (InputStream bytecode = LevelChunkSectionMixin.class.getResourceAsStream(resource)) {
            assertNotNull(bytecode, "compiled mixin class must be available to the regression test");
            ClassNode node = new ClassNode();
            new ClassReader(bytecode).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }
    }

    private static boolean hasAnnotation(
            java.util.List<org.objectweb.asm.tree.AnnotationNode> visible,
            java.util.List<org.objectweb.asm.tree.AnnotationNode> invisible,
            String descriptor) {
        return (visible != null && visible.stream().anyMatch(annotation -> annotation.desc.equals(descriptor)))
                || (invisible != null && invisible.stream().anyMatch(annotation -> annotation.desc.equals(descriptor)));
    }
}
