package net.caffeinemc.mods.lithium.common.block.entity.inventory_change_tracking;

import net.caffeinemc.mods.lithium.common.hopper.LithiumStackList;

public interface InventoryChangeEmitter {
    void lithium$emitStackListReplaced();

    void lithium$emitRemoved();

    void lithium$emitContentModified();

    void lithium$emitFirstComparatorAdded();

    void lithium$forwardContentChangeOnce(InventoryChangeListener inventoryChangeListener, LithiumStackList stackList);

    void lithium$forwardMajorInventoryChanges(InventoryChangeListener inventoryChangeListener);

    void lithium$stopForwardingMajorInventoryChanges(InventoryChangeListener inventoryChangeListener);

    default void emitCallbackReplaced() {
        this.lithium$emitRemoved();
    }
}
