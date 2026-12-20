package com.hiword9.rprenames.mod;

import com.hiword9.rprenames.api.core.rename.Rename;
import com.hiword9.rprenames.api.ext.renames_manager.CompositeRenamesProvider;
import com.hiword9.rprenames.mod.impl.renames_manager.favorite.FavoritesFileManager;
import com.hiword9.rprenames.mod.impl.renames_manager.favorite.FavoritesManager;
import com.hiword9.rprenames.mod.impl.renames_manager.updatable.parser.cem.CEMParser;
import com.hiword9.rprenames.mod.impl.renames_manager.updatable.parser.CITParser;
import com.hiword9.rprenames.mod.impl.renames_manager.updatable.parser.item_model.ItemModelParser;
import com.hiword9.rprenames.mod.impl.renames_manager.updatable.parser.item_model.properties.BuiltinRenameProperties;
import com.hiword9.rprenames.mod.impl.renames_manager.updatable.UpdatableRenamesManager;
import com.hiword9.rprenames.mod.item_group.RPRenamesItemGroup;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.minecraft.world.item.CreativeModeTab;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Path;
import java.util.function.BiConsumer;

public class RPRenames {
    public static final String MOD_ID = "rprenames";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final Identifier RENAMES_RELOADER_ID = Identifier.fromNamespaceAndPath(MOD_ID, "renames_reloader");

    public static final CompositeRenamesProvider<Rename> renamesProvider = new CompositeRenamesProvider<>();

    public static final UpdatableRenamesManager updatableRenamesManager = new UpdatableRenamesManager();
    public static final ItemModelParser itemModelParser = new ItemModelParser(updatableRenamesManager);
    public static final CITParser citParser = new CITParser(updatableRenamesManager);
    public static final CEMParser cemParser = new CEMParser(updatableRenamesManager);

    private static FavoritesManager favoritesManager;

    public static Path getConfigPath() {
        return Settings.getConfigDir().resolve(MOD_ID);
    }

    public static Path getConfigPathFavorite() {
        return getConfigPath().resolve("favorite");
    }

    public static File getModConfigFile() {
        return new File(Settings.getConfigDir().toFile(), MOD_ID + ".json");
    }

    public static FavoritesManager getFavoritesManager() {
        if (favoritesManager == null) {
            favoritesManager = new FavoritesManager(new FavoritesFileManager(getConfigPathFavorite()));
        }
        return favoritesManager;
    }

    public static void onInit() {
        LOGGER.info("RPRenames author like coca-cola zero, but don't tell anyone");

        BuiltinRenameProperties.bootstrap();

        renamesProvider.providers.add(updatableRenamesManager);

        updatableRenamesManager.parsers().add(itemModelParser);
        updatableRenamesManager.parsers().add(citParser);
        updatableRenamesManager.parsers().add(cemParser);

        getFavoritesManager().loadSavedFavorites();
    }

    public static Identifier asId(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @SuppressWarnings("unchecked")
    public static <T extends PermissionSetSupplier> void registerCommand(CommandDispatcher<T> dispatcher, CommandBuildContext registryAccess) {
        RPRenamesCommand.register((CommandDispatcher<PermissionSetSupplier>) dispatcher, registryAccess);
    }

    public static void registerItemGroup(BiConsumer<Identifier, CreativeModeTab> registry) {
        RPRenamesItemGroup.register(registry);
    }
}
