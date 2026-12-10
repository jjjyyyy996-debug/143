package com.example.videoscreens;

import com.example.videoscreens.block.ScreenBlock;
import com.example.videoscreens.block.ScreenBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModRegistry {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, VideoScreensMod.MOD_ID);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, VideoScreensMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITIES, VideoScreensMod.MOD_ID);

    public static final RegistryObject<Block> SCREEN_BLOCK = BLOCKS.register("screen", ScreenBlock::new);
    public static final RegistryObject<Item> SCREEN_ITEM = ITEMS.register("screen",
            () -> new BlockItem(SCREEN_BLOCK.get(), new Item.Properties().tab(CreativeModeTab.TAB_REDSTONE)));
    public static final RegistryObject<BlockEntityType<ScreenBlockEntity>> SCREEN_BE = BLOCK_ENTITIES.register("screen",
            () -> BlockEntityType.Builder.of(ScreenBlockEntity::new, SCREEN_BLOCK.get()).build(null));
}
