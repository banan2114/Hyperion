package dev.hyperion.ui.compat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.packs.metadata.MetadataSectionType;

import java.util.Collections;
import java.util.List;

/**
 * Порт ImmediatelyFast: секция метаданных ресурс-пака "immediatelyfast" —
 * паки объявляют, какие оптимизации совместимы с их core-шейдерами.
 * Ключ сохранён как у оригинала для совместимости с существующими паками.
 */
public record ImmediatelyFastResourcePackMetadata(List<String> compatibleFeatures) {

    public static final ImmediatelyFastResourcePackMetadata DEFAULT = new ImmediatelyFastResourcePackMetadata(Collections.emptyList());
    public static final Codec<ImmediatelyFastResourcePackMetadata> CODEC = RecordCodecBuilder.create(instance ->
            instance.group(
                    Codec.STRING.listOf().fieldOf("compatible_features").forGetter(ImmediatelyFastResourcePackMetadata::compatibleFeatures)
            ).apply(instance, ImmediatelyFastResourcePackMetadata::new)
    );
    public static final MetadataSectionType<ImmediatelyFastResourcePackMetadata> SERIALIZER =
            MetadataSectionType.fromCodec("immediatelyfast", CODEC);
}
