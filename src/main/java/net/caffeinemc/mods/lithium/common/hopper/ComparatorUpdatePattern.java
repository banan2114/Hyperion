package net.caffeinemc.mods.lithium.common.hopper;

import net.minecraft.world.level.block.entity.BlockEntity;

public enum ComparatorUpdatePattern {
    NO_UPDATE {
    //example: empty inventory, inventory that does not send comparator updates on hopper pull attempt

        @Override
        public ComparatorUpdatePattern thenUpdate() {
            return UPDATE;
        }

        @Override
        public ComparatorUpdatePattern thenDecrementUpdateIncrementUpdate() {
            return DECREMENT_UPDATE_INCREMENT_UPDATE;
        }
    },
    UPDATE {
        //example: inventory with items, but removing any single item does not change the signal strength
        @Override
        public void apply(BlockEntity blockEntity, LithiumStackList stackList) {
            blockEntity.setChanged();
        }

        @Override
        public ComparatorUpdatePattern thenDecrementUpdateIncrementUpdate() {
            return UPDATE_DECREMENT_UPDATE_INCREMENT_UPDATE;
        }
    },
    DECREMENT_UPDATE_INCREMENT_UPDATE {
        //example: inventory with items, but removing the first item reduces the signal strength
        @Override
        public void apply(BlockEntity blockEntity, LithiumStackList stackList) {
            stackList.setReducedSignalStrengthOverride();
            blockEntity.setChanged();
            stackList.clearSignalStrengthOverride();
            blockEntity.setChanged();
        }

        @Override
        public boolean isChainable() {
            return false;
        }
    },
    UPDATE_DECREMENT_UPDATE_INCREMENT_UPDATE {
        //example: inventory with items, removing the first item does not reduce the signal strength,
        // but there is another item that will reduce the signal strength when removed
        @Override
        public void apply(BlockEntity blockEntity, LithiumStackList stackList) {
            blockEntity.setChanged();
            stackList.setReducedSignalStrengthOverride();
            blockEntity.setChanged();
            stackList.clearSignalStrengthOverride();
            blockEntity.setChanged();
        }

        @Override
        public boolean isChainable() {
            return false;
        }
    };

    public void apply(BlockEntity blockEntity, LithiumStackList stackList) {

    }

    public ComparatorUpdatePattern thenUpdate() {
        return this;
    }

    public ComparatorUpdatePattern thenDecrementUpdateIncrementUpdate() {
        return this;
    }

    public boolean isChainable() {
        return true;
    }
}
