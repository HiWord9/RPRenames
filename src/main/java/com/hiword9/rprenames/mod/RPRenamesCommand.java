package com.hiword9.rprenames.mod;

import com.hiword9.rprenames.api.core.rename.Rename;
import com.hiword9.rprenames.api.ext.rename.Informative;
import com.hiword9.rprenames.mod.util.PropertiesHelper;
import com.hiword9.rprenames.mod.util.VisibilityHelper;
import com.hiword9.rprenames.util.Util;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.serialization.DynamicOps;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.core.component.TypedDataComponent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import static com.hiword9.rprenames.util.Util.*;

public class RPRenamesCommand {
    public static void register(CommandDispatcher<PermissionSetSupplier> dispatcher, CommandBuildContext commandRegistryAccess) {
        dispatcher.register(literal(RPRenames.MOD_ID)
                .then(literal("info")
                        .executes(context -> info(context.getSource())))
                .then(literal("list")
                        .executes(context -> list(context.getSource()))
                        .then(argument("item", itemArgument())
                                .executes(context -> list(context.getSource(), ItemArgument.getItem(context, "item").item().value()))))
                .then(literal("solveRegex")
                        .then(argument("regex", StringArgumentType.greedyString())
                                .executes(context -> solveRegex(context.getSource(), StringArgumentType.getString(context, "regex")))))
                .then(literal("disableHints")
                        .executes(context -> disableHints(context.getSource()))));
    }

    private static int disableHints(PermissionSetSupplier source) {
        config().disableTooltipHints = !config().disableTooltipHints;
        config().write();
        if (config().disableTooltipHints) {
            sendFeedback(
                    Component.translatable("rprenames.command.disableHints.disabled")
                    .withStyle(ChatFormatting.GOLD)
            );
            sendFeedback(
                    Component.translatable(
                            "rprenames.command.disableHints.howToTurnOn",
                            Component.translatable("rprenames.gui.tooltipHint.disable.command")
                                    .withStyle(ChatFormatting.GREEN))
                            .withStyle(ChatFormatting.GOLD)
            );
        } else {
            sendFeedback(
                    Component.translatable("rprenames.command.disableHints.enabled")
                    .withStyle(ChatFormatting.GOLD)
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    public static int info(PermissionSetSupplier source) {
        ItemStack itemStack = player().getItemInHand(InteractionHand.MAIN_HAND);
        if (itemStack.isEmpty()) {
            sendFeedback(
                    Component.translatable("rprenames.command.info.noItemGiven")
                    .withStyle(ChatFormatting.RED)
            );
            return Command.SINGLE_SUCCESS;
        }

        Rename matchRename = null;

        var renames = RPRenames.renamesProvider.getAllRenames();
        if (!renames.isEmpty()) {
            matchRename = getMatch(renames, itemStack);
        }

        if (!(matchRename instanceof Informative informative)) {
            sendFeedback(
                    Component.translatable("rprenames.command.info.noRenamesFound")
                    .withStyle(ChatFormatting.RED)
            );
            return Command.SINGLE_SUCCESS;
        }

        sendFeedback(
                Component.translatable("rprenames.command.info.foundProperties")
                .withStyle(ChatFormatting.YELLOW)
        );
        print(informative.getInfo(), source);

        return Command.SINGLE_SUCCESS;
    }

    private static void print(List<Component> lines, PermissionSetSupplier source) {
        for (Component text : lines) {
            sendFeedback(text);
        }
    }

    public static int list(PermissionSetSupplier source) {
        return list(source, player().getItemInHand(InteractionHand.MAIN_HAND).getItem());
    }

    public static int list(PermissionSetSupplier source, Item item) {
        var renames = RPRenames.renamesProvider.getRenames(item).stream()
                .filter(VisibilityHelper::shouldBeVisible).toList();
        if (!renames.isEmpty()) {
            sendFeedback(
                    Component.translatable(
                            "rprenames.command.list.foundRenames",
                            Component.translatable(item.getDescriptionId())
                    )
            );
            printRenameList(renames, source);
        } else {
            sendFeedback(
                    Component.translatable(
                            "rprenames.command.list.noRenamesFound",
                            Component.translatable(item.getDescriptionId())
                    ).withStyle(ChatFormatting.RED)
            );
        }

        return Command.SINGLE_SUCCESS;
    }

    private static int solveRegex(PermissionSetSupplier source, String regex) {
        String result = PropertiesHelper.solveRegex(PropertiesHelper.parseEscapes(regex));
        Pattern pattern = Pattern.compile(regex);
        if (pattern.matcher(result).matches()) {
            sendFeedback(
                    Component.nullToEmpty(result).copy()
                    .withStyle(Style.EMPTY
                            .withColor(ChatFormatting.LIGHT_PURPLE)
                            .withHoverEvent(new HoverEvent.ShowText(Component.nullToEmpty(regex)))
                            .withClickEvent(new ClickEvent.CopyToClipboard(result))
                    )
            );
        } else {
            sendError(
                    Component.translatable("rprenames.command.solveRegex.error")
                    .withStyle(Style.EMPTY
                            .withColor(ChatFormatting.RED)
                            .withHoverEvent(new HoverEvent.ShowText(
                                    Component.nullToEmpty(regex).copy()
                                            .withStyle(ChatFormatting.RED)
                            ))
                    )
            );
        }
        return Command.SINGLE_SUCCESS;
    }

    private static Rename getMatch(List<Rename> renames, ItemStack stack) {
        for (Rename r : renames) if (r.matchesStack(stack)) return r;
        return null;
    }

    private static void printRenameList(List<Rename> renames, PermissionSetSupplier source) {
        RPRenames.LOGGER.warn("Generating give commands with components, this may crash!");
        RPRenames.LOGGER.warn("If it is, please report the accident to https://github.com/HiWord9/RPRenames/issues");
        for (Rename r : renames) {
            ItemStack itemStack = r.toStack();

            String components = getComponentsCommandArgument(source, itemStack);

            String giveCommand = "/give @s "
                    + Util.idFromItem(itemStack.getItem())
                    + components
                    + (itemStack.getCount() > 1 ? " " + itemStack.getCount() : "");

            ClickEvent runGive = new ClickEvent.RunCommand(giveCommand);
            sendFeedback(
                    Component.translatable("rprenames.command.list.givePrefix")
                    .withStyle(Style.EMPTY
                            .withColor(ChatFormatting.GRAY)
                            .withClickEvent(runGive)
                            .withInsertion(giveCommand)
                            .withHoverEvent(new HoverEvent.ShowText(
                                    Component.translatable("rprenames.command.list.runGive")
                            ))
                    )
                    .append(itemStack.getDisplayName().copy()
                            .withStyle(style -> style.withClickEvent(
                                    new ClickEvent.CopyToClipboard(r.getName().getString())
                            ))
                    )
            );
        }
    }

    @SuppressWarnings("unchecked") // I am not quiet sure that this will not crash, but let's try as beta
    private static <T> String getComponentsCommandArgument(PermissionSetSupplier source, ItemStack stack) {
        if (!(stack.getComponents() instanceof PatchedDataComponentMap)) return "";

        DataComponentPatch changes = ((PatchedDataComponentMap) stack.getComponents()).asPatch();
        if (changes.isEmpty()) return "";

        StringBuilder resultBuilder = new StringBuilder();

        resultBuilder.append("[");

        for (TypedDataComponent<?> component : changes.split().added()) {
            DataComponentType<T> componentType = (DataComponentType<T>) component.type();

            Identifier id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(componentType);
            T data = (T) component.value();
            DynamicOps<Tag> nbtOps = player().registryAccess().createSerializationContext(NbtOps.INSTANCE);
            Optional<Tag> optionalDataResult = componentType.codecOrThrow().encodeStart(nbtOps, data).result();

            if (optionalDataResult.isEmpty()) continue;

            resultBuilder.append(id);
            resultBuilder.append("=");
            resultBuilder.append(optionalDataResult.get());
            resultBuilder.append(",");
        }
        if (resultBuilder.charAt(resultBuilder.length() - 1) == ',') {
            resultBuilder.deleteCharAt(resultBuilder.length() - 1);
        }
        resultBuilder.append("]");

        return resultBuilder.toString();
    }

    private static void sendFeedback(Component message) {
        client().gui.hud.getChat().addClientSystemMessage(message);
        client().getNarrator().saySystemChatQueued(message);
    }

    private static void sendError(Component message) {
        sendFeedback(Component.empty().append(message).withStyle(ChatFormatting.RED));
    }

    private static LiteralArgumentBuilder<PermissionSetSupplier> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private static <T> RequiredArgumentBuilder<PermissionSetSupplier, T> argument(String name, ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    // NeoForge client command source does not implement ParseContext / SuggestionContext
    private static ArgumentType<ItemInput> itemArgument() {
        var item = ItemArgument.item();
        return new ArgumentType<>() {
            @Override
            public ItemInput parse(StringReader reader) throws CommandSyntaxException {
                return item.parse(reader);
            }

            @Override
            public <S> ItemInput parse(StringReader reader, S source) throws CommandSyntaxException {
                if (source instanceof ParseContext) return item.parse(reader, source);
                return item.parse(reader, clientParseContext());
            }

            @Override
            @SuppressWarnings("unchecked")
            public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
                if (context.getSource() instanceof SuggestionContext) return item.listSuggestions(context, builder);
                return item.listSuggestions(((CommandContext<Object>) context).copyFor(clientParseContext()), builder);
            }

            @Override
            public Collection<String> getExamples() {
                return item.getExamples();
            }
        };
    }

    private static SuggestionContext clientParseContext() {
        assert client().getConnection() != null;
        return client().getConnection().getSuggestionsProvider();
    }
}
