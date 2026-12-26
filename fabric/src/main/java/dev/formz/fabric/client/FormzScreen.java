package dev.formz.fabric.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.formz.core.FormzException;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** FormZ content browser, drawn in a fixed 290 by 234 GUI-pixel canvas. */
public final class FormzScreen extends Screen {
    static final int WINDOW_WIDTH = 290, WINDOW_HEIGHT = 234, CELL = 18;
    private static final int GRID_X = 8, GRID_Y = 46, GRID_COLUMNS = 9, GRID_ROWS = 5;
    private static final int PANEL = 0xFFC6C6C6, BORDER = 0xFF000000, SLOT = 0xFF8B8B8B;
    private static final int LIGHT = 0xFFFFFFFF, SHADOW = 0xFF555555, SLOT_DARK = 0xFF373737;
    private static final int TEXT = 0xFF404040, WHITE = 0xFFFFFFFF, HOVER = 0xFFA8C8A8;
    private static final Set<String> FAVORITES = new LinkedHashSet<>();
    private static final LinkedHashSet<String> RECENT = new LinkedHashSet<>();
    private static boolean hasLastPack;
    private static String lastPack = "";

    private enum Page { PACKS, CONTENT }
    private enum Filter { ALL, FURNITURE, BLOCKS, ITEMS, FAVORITES, RECENT }
    private Page page = Page.PACKS;
    private Filter filter = Filter.ALL;
    private String packId = "";
    private String query = "";
    private int scroll, dragOffset, moveSource = -1;
    private boolean draggingScrollbar, tutorialOpen;
    private FormzContent.Entry selected;
    private EditBox search;
    private Component status = Component.empty();
    private long statusUntil;

    private record PackCard(String id, String name, int count, FormzContent.Entry icon) {}

    public FormzScreen() {
        super(Component.translatable("formz.menu.title"));
        if (hasLastPack) { page = Page.CONTENT; packId = lastPack; }
    }
    private int left() { return Math.max(0, (width - WINDOW_WIDTH) / 2); }
    private int top() { return Math.max(0, (height - WINDOW_HEIGHT) / 2); }
    private int gx() { return left() + GRID_X; }
    private int gy() { return top() + GRID_Y; }
    private int maxScroll() { return Math.max(0, (contentEntries().size() + GRID_COLUMNS - 1) / GRID_COLUMNS - GRID_ROWS); }

    /** Compatibility helper for client integrations that address content-grid cells. */
    public int[] cellCenter(int index) {
        if (page == Page.PACKS) return new int[]{left() + 8 + 67, top() + 28 + 20};
        return new int[]{gx() + index % GRID_COLUMNS * CELL + CELL / 2,
                gy() + index / GRID_COLUMNS * CELL + CELL / 2};
    }

    /** Opens a pack directly, for integrations and reload workflows. */
    public void selectTab(String selectedPack) {
        packId = selectedPack == null ? "" : selectedPack;
        lastPack = packId; hasLastPack = true;
        page = Page.CONTENT; filter = Filter.ALL; query = ""; scroll = 0; selected = null; refresh();
    }

    @Override protected void init() {
        clearWidgets();
        int x = left(), y = top();
        if (page == Page.PACKS) {
            return;
        }
        addRenderableWidget(Button.builder(Component.literal("< Pack"), b -> backToPacks())
                .bounds(x + 8, y + 8, 44, 16).build());
        search = new EditBox(font, x + 152, y + 8, 130, 16, Component.translatable("formz.menu.search"));
        search.setHint(Component.translatable("formz.menu.search_hint"));
        search.setValue(query);
        search.setResponder(value -> { query = value; scroll = 0; selected = null; });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.literal("Take 1"), b -> take(1))
                .bounds(x + 188, y + 164, 90, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Take 64"), b -> take(64))
                .bounds(x + 188, y + 183, 90, 16).build());
        addRenderableWidget(Button.builder(Component.literal("☆ Favorite"), b -> toggleFavorite())
                .bounds(x + 188, y + 202, 90, 16).build());
    }

    private List<PackCard> packs() {
        Map<String, List<FormzContent.Entry>> grouped = new LinkedHashMap<>();
        for (var e : FormzContent.entries()) grouped.computeIfAbsent(e.packId(), ignored -> new ArrayList<>()).add(e);
        List<PackCard> result = new ArrayList<>();
        result.add(new PackCard("", "All", FormzContent.entries().size(), FormzContent.entries().stream()
                .filter(FormzContent.Entry::placeable).findFirst().orElse(null)));
        grouped.forEach((id, entries) -> result.add(new PackCard(id, entries.getFirst().packName(), entries.size(),
                entries.stream().filter(FormzContent.Entry::placeable).findFirst().orElse(null))));
        return result;
    }

    private List<FormzContent.Entry> contentEntries() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        return FormzContent.entries().stream()
                .filter(e -> packId.isEmpty() || e.packId().equals(packId))
                .filter(e -> switch (filter) {
                    case ALL -> true;
                    case FURNITURE -> e.kind() == FormzContent.Kind.FURNITURE;
                    case BLOCKS -> e.kind() == FormzContent.Kind.BLOCK;
                    case ITEMS -> e.kind() == FormzContent.Kind.ITEM;
                    case FAVORITES -> FAVORITES.contains(e.key());
                    case RECENT -> RECENT.contains(e.key());
                })
                .filter(e -> q.isEmpty() || (e.name() + " " + e.id() + " " + e.packName() + " " + e.key())
                        .toLowerCase(Locale.ROOT).contains(q))
                .sorted(Comparator.comparing(FormzContent.Entry::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(FormzContent.Entry::key)).toList();
    }

    private void backToPacks() {
        page = Page.PACKS; packId = ""; query = ""; scroll = 0; selected = null; refresh();
    }
    private void choosePack(PackCard card) {
        packId = card.id(); page = Page.CONTENT; filter = Filter.ALL;
        lastPack = packId; hasLastPack = true;
        query = ""; scroll = 0; selected = null; refresh();
    }
    private void refresh() { clearWidgets(); init(); }

    private void reload() {
        if (minecraft.level != null && !minecraft.hasSingleplayerServer()) {
            setStatus("Reload is only available in singleplayer."); return;
        }
        try {
            var report = FormzContent.reload();
            minecraft.reloadResourcePacks();
            setStatus("Reloaded " + report.packs() + " packs, " + report.entries() + " items, " + report.errors() + " errors.");
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            setStatus(e.getMessage());
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int x = left(), y = top();
        panel(g, x, y, WINDOW_WIDTH, WINDOW_HEIGHT);
        if (page == Page.PACKS) drawPackPage(g, x, y, mouseX, mouseY);
        else drawContentPage(g, x, y, mouseX, mouseY);
        if (tutorialOpen) drawTutorial(g, mouseX, mouseY);
        if (page == Page.CONTENT && System.currentTimeMillis() < statusUntil)
            g.text(font, ellipsis(status.getString(), 270), x + 8, y + 222, 0xFF303030, false);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void drawPackPage(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        g.text(font, Component.translatable("formz.menu.title"), x + 8, y + 8, TEXT, false);
        String subtitle = System.currentTimeMillis() < statusUntil ? status.getString() : "Choose a content pack";
        g.text(font, Component.literal(ellipsis(subtitle, isOperator() ? 164 : 274)), x + 8, y + 19, TEXT, false);
        if (isOperator()) {
            buttonShell(g, x + 178, y + 6, 42, 18, "Studio");
            buttonShell(g, x + 222, y + 6, 40, 18, "Reload");
        }
        buttonShell(g, x + 264, y + 6, 18, 18, "?");
        List<PackCard> cards = packs();
        int rows = (cards.size() + 1) / 2;
        int max = Math.max(0, rows - 4);
        scroll = Math.max(0, Math.min(scroll, max));
        for (int row = 0; row < 4 && row + scroll < rows; row++) for (int col = 0; col < 2; col++) {
            int index = (row + scroll) * 2 + col;
            if (index >= cards.size()) continue;
            PackCard card = cards.get(index);
            int cx = x + 8 + col * 139, cy = y + 28 + row * 44;
            boolean over = inside(mx, my, cx, cy, 135, 40);
            slotBox(g, cx, cy, 135, 40, over ? 0xFF9D9D9D : SLOT);
            slotBox(g, cx + 6, cy + 6, 30, 28, SLOT);
            if (card.icon() != null && card.icon().item() != null)
                g.item(new ItemStack(card.icon().item()), cx + 12, cy + 11);
            else g.text(font, Component.literal("F"), cx + 17, cy + 16, WHITE, true);
            g.text(font, Component.literal(ellipsis(card.name(), 90)), cx + 42, cy + 8, WHITE, true);
            g.text(font, Component.literal(card.count() + (card.count() == 1 ? " item" : " items")), cx + 42, cy + 23, 0xFFE8E8E8, true);
            if (over && font.width(card.name()) > 90) tooltip(g, card.name(), mx, my);
        }
        if (rows > 4) drawPackScrollbar(g, x, y, rows, max);
    }

    private void drawContentPage(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        String name = packId.isEmpty() ? "All packs" : packs().stream().filter(p -> p.id().equals(packId))
                .map(PackCard::name).findFirst().orElse(packId);
        g.text(font, Component.literal(ellipsis(name, 92)), x + 56, y + 12, TEXT, false);
        if (font.width(name) > 92 && inside(mx, my, x + 56, y + 8, 92, 16)) tooltip(g, name, mx, my);
        drawTabs(g, x, y, mx, my);
        List<FormzContent.Entry> entries = contentEntries();
        int maximum = Math.max(0, (entries.size() + 8) / 9 - 5);
        scroll = Math.max(0, Math.min(scroll, maximum));
        FormzContent.Entry hovered = null;
        for (int row = 0; row < 5; row++) for (int col = 0; col < 9; col++) {
            int cell = row * 9 + col, index = scroll * 9 + cell;
            int sx = x + 8 + col * CELL, sy = y + 46 + row * CELL;
            boolean over = inside(mx, my, sx, sy, CELL, CELL);
            slotBox(g, sx, sy, CELL, CELL, over ? 0xFFAAAAAA : SLOT);
            if (index < entries.size()) {
                FormzContent.Entry e = entries.get(index);
                if (e.item() != null) g.item(new ItemStack(e.item()), sx + 1, sy + 1);
                boolean active = selected != null && selected.key().equals(e.key());
                if (active) g.fill(sx + 2, sy + 2, sx + 4, sy + 16, 0xFFFFFF55);
                if (over) hovered = e;
            }
        }
        drawScrollbar(g, x, y, entries.size(), maximum);
        drawInventory(g, x, y);
        drawDetails(g, x, y, mx, my);
        if (hovered != null) {
            String label = hovered.name() + " · " + hovered.key();
            if (hovered.item() != null) g.setTooltipForNextFrame(font, new ItemStack(hovered.item()), mx, my);
            if (font.width(label) > CELL * 5 && hovered.item() == null) tooltip(g, label, mx, my);
        }
        if (entries.isEmpty()) g.text(font, Component.literal("No items"), x + 8, y + 50, TEXT, false);
    }

    private void drawTabs(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        String[] labels = {"All", "Furn.", "Blocks", "Items", "Fav.", "Recent"};
        String[] fullLabels = {"All", "Furniture", "Blocks", "Items", "Favorites", "Recent"};
        for (int i = 0; i < 6; i++) {
            int tx = x + 8 + i * 46;
            boolean active = filter.ordinal() == i;
            slotBox(g, tx, y + 28, 44, 14, active ? 0xFF9DA6C9 : SLOT);
            g.text(font, Component.literal(labels[i]), tx + 3, y + 31, WHITE, true);
            if (!labels[i].equals(fullLabels[i]) && inside(mx, my, tx, y + 28, 44, 14))
                tooltip(g, fullLabels[i], mx, my);
        }
    }

    private void drawDetails(GuiGraphicsExtractor g, int x, int y, int mx, int my) {
        slotBox(g, x + 184, y + 46, 98, 180, SLOT);
        if (selected == null) {
            g.text(font, Component.literal("Select an item"), x + 191, y + 54, WHITE, true);
            g.text(font, Component.literal("to view details"), x + 191, y + 65, WHITE, true);
            return;
        }
        if (selected.item() != null) g.item(new ItemStack(selected.item()), x + 224, y + 54);
        String fullName = selected.name();
        g.text(font, Component.literal(ellipsis(fullName, 84)), x + 191, y + 82, WHITE, true);
        g.text(font, Component.literal(ellipsis(selected.packName(), 84)), x + 191, y + 96, 0xFFE8E8E8, true);
        String info = switch (selected.definition()) {
            case dev.formz.core.content.ContentDefinition.Furniture f -> "Furniture · " + f.size().width() + "×" + f.size().height() + "×" + f.size().depth();
            case dev.formz.core.content.ContentDefinition.Block b -> "Block · " + b.size().width() + "×" + b.size().height() + "×" + b.size().depth();
            case dev.formz.core.content.ContentDefinition.Item i -> "Item · stack " + i.maxStackSize();
            default -> selected.kind().name();
        };
        g.text(font, Component.literal(ellipsis(info, 84)), x + 191, y + 109, 0xFFE8E8E8, true);
        String description = selected.description().isBlank() ? "" : selected.description();
        g.text(font, Component.literal(ellipsis(description, 84)), x + 191, y + 122, 0xFFE8E8E8, true);
        if (font.width(fullName) > 84 && inside(mx, my, x + 191, y + 80, 84, 14)) tooltip(g, fullName, mx, my);
        if (font.width(selected.packName()) > 84 && inside(mx, my, x + 191, y + 94, 84, 14)) tooltip(g, selected.packName(), mx, my);
        if (font.width(info) > 84 && inside(mx, my, x + 191, y + 107, 84, 14)) tooltip(g, info, mx, my);
        if (font.width(description) > 84 && inside(mx, my, x + 191, y + 120, 84, 14)) tooltip(g, description, mx, my);
        if (!selected.placeable()) g.text(font, Component.literal("Preview only"), x + 191, y + 140, 0xFFFFCC77, true);
        if (FAVORITES.contains(selected.key())) g.text(font, Component.literal("★ Favorite"), x + 191, y + 151, 0xFFFFFF77, true);
    }

    private void drawInventory(GuiGraphicsExtractor g, int x, int y) {
        g.text(font, Component.translatable("formz.menu.inventory"), x + 8, y + 140, TEXT, false);
        if (minecraft.player == null) {
            for (int row = 0; row < 4; row++) for (int col = 0; col < 9; col++)
                slotBox(g, x + 8 + col * CELL, y + 150 + row * CELL + (row == 3 ? 4 : 0), CELL, CELL, SLOT);
            return;
        }
        Inventory inventory = minecraft.player.getInventory();
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++) {
            int slot = 9 + row * 9 + col;
            drawInventorySlot(g, inventory.getItem(slot), slot, x + 8 + col * CELL, y + 150 + row * CELL);
        }
        for (int col = 0; col < 9; col++)
            drawInventorySlot(g, inventory.getItem(col), col, x + 8 + col * CELL, y + 208);
    }

    private void drawInventorySlot(GuiGraphicsExtractor g, ItemStack stack, int slot, int sx, int sy) {
        boolean selectedHotbar = minecraft.player != null && slot == minecraft.player.getInventory().getSelectedSlot();
        slotBox(g, sx, sy, CELL, CELL, slot == moveSource ? HOVER : selectedHotbar ? 0xFFAAAAAA : SLOT);
        if (!stack.isEmpty()) { g.item(stack, sx + 1, sy + 1); g.itemDecorations(font, stack, sx + 1, sy + 1); }
    }

    private void drawScrollbar(GuiGraphicsExtractor g, int x, int y, int total, int maximum) {
        int sx = x + 172, sy = y + 46, h = 90;
        g.fill(sx, sy, sx + 6, sy + h, maximum == 0 ? 0xFFAAAAAA : 0xFF555555);
        if (maximum == 0) return;
        int visibleRows = 5, rows = Math.max(1, (total + 8) / 9);
        int thumb = Math.max(16, h * visibleRows / rows);
        int ty = sy + (h - thumb) * scroll / maximum;
        g.fill(sx, ty, sx + 6, ty + thumb, 0xFFC7C7C7);
        g.fill(sx, ty, sx + 1, ty + thumb, WHITE);
    }

    private void drawPackScrollbar(GuiGraphicsExtractor g, int x, int y, int rows, int maximum) {
        int sx = x + 276, sy = y + 28, h = 176;
        g.fill(sx, sy, sx + 6, sy + h, 0xFF555555);
        int thumb = Math.max(18, h * 4 / rows);
        int ty = sy + (h - thumb) * scroll / maximum;
        g.fill(sx, ty, sx + 6, ty + thumb, 0xFFC7C7C7);
    }

    private void drawTutorial(GuiGraphicsExtractor g, int mx, int my) {
        int x = left() + 32, y = top() + 42, w = 226, h = 148;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, BORDER);
        g.fill(x, y, x + w, y + h, 0xFFE2E2E2);
        g.text(font, Component.literal("FormZ Guide"), x + 10, y + 10, TEXT, false);
        String[] lines = {"1. Choose a pack to browse its content.", "2. Use tabs and search to filter.",
                "3. Select an item, then Take 1 or Take 64.", "4. Click ☆ to toggle favorites.",
                "Mouse wheel scrolls one row."};
        for (int i = 0; i < lines.length; i++) g.text(font, Component.literal(lines[i]), x + 10, y + 32 + i * 13, TEXT, false);
        buttonShell(g, x + w - 70, y + h - 25, 60, 18, "Close");
    }

    private boolean isOperator() {
        if (minecraft.player == null) return false;
        // The pack folder is the player's own in singleplayer, with or without cheats.
        if (minecraft.hasSingleplayerServer()) return true;
        return minecraft.player.connection.getCommands().getRoot().getChild("gamemode") != null;
    }

    private void toggleFavorite() {
        if (selected == null) { setStatus("Select an item first."); return; }
        if (!FAVORITES.add(selected.key())) FAVORITES.remove(selected.key());
    }
    private void take(int count) {
        if (selected == null) { setStatus("Select an item first."); return; }
        if (!selected.placeable()) { setStatus("This content is preview-only."); return; }
        if (minecraft.player == null) { setStatus("Open a world first."); return; }
        if (!minecraft.player.hasInfiniteMaterials()) { setStatus("Taking items requires Creative mode."); return; }
        ItemStack stack = new ItemStack(selected.item());
        stack.setCount(count);
        if (minecraft.hasSingleplayerServer()) {
            var server = minecraft.getSingleplayerServer();
            var playerId = minecraft.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                boolean added = false;
                if (player != null) {
                    ItemStack remaining = stack.copy();
                    while (!remaining.isEmpty()) {
                        ItemStack part = remaining.copyWithCount(Math.min(remaining.getCount(), remaining.getMaxStackSize()));
                        int size = part.getCount();
                        // add() takes the items out of the stack it is given; what is left did not fit.
                        player.getInventory().add(part);
                        int moved = size - part.getCount();
                        if (moved == 0) break;
                        remaining.shrink(moved);
                    }
                    added = remaining.getCount() != stack.getCount();
                    player.containerMenu.broadcastChanges();
                }
                boolean result = added;
                minecraft.execute(() -> setStatus(result ? "Added to inventory." : "Inventory is full."));
            });
            return;
        }
        ItemStack remaining = stack.copy();
        Inventory inventory = minecraft.player.getInventory();
        for (int i = 0; i < 36 && !remaining.isEmpty(); i++) {
            ItemStack existing = inventory.getItem(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, remaining)
                    && existing.getCount() < existing.getMaxStackSize()) {
                int moved = Math.min(remaining.getCount(), existing.getMaxStackSize() - existing.getCount());
                existing.grow(moved); remaining.shrink(moved);
            }
        }
        for (int i = 0; i < 36 && !remaining.isEmpty(); i++) if (inventory.getItem(i).isEmpty()) {
            int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
            ItemStack part = remaining.copyWithCount(moved); inventory.setItem(i, part); remaining.shrink(moved);
            minecraft.gameMode.handleCreativeModeItemAdd(part, i < 9 ? 36 + i : i);
        }
        setStatus(remaining.isEmpty() ? "Added to inventory." : "Inventory is partly full.");
    }

    private void setStatus(String text) { status = Component.literal(text); statusUntil = System.currentTimeMillis() + 3500; }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y(); int x = left(), y = top();
        if (tutorialOpen) {
            if (inside(mx, my, x + 32 + 226 - 70, y + 42 + 148 - 25, 60, 18) || event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                tutorialOpen = false; return true;
            }
            return true;
        }
        if (page == Page.PACKS) {
            if (inside(mx, my, x + 264, y + 6, 18, 18)) { tutorialOpen = true; return true; }
            if (isOperator() && inside(mx, my, x + 178, y + 6, 42, 18)) { minecraft.gui.setScreen(new StudioScreen()); return true; }
            if (isOperator() && inside(mx, my, x + 222, y + 6, 40, 18)) { reload(); return true; }
            List<PackCard> cards = packs();
            int row = (int) ((my - y - 28) / 44) + scroll;
            int col = (int) ((mx - x - 8) / 139);
            if (row >= 0 && row < 4 && col >= 0 && col < 2 && inside(mx, my, x + 8 + col * 139, y + 28 + (row - scroll) * 44, 135, 40)) {
                int index = row * 2 + col;
                if (index < cards.size() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) choosePack(cards.get(index));
                return true;
            }
            if (inside(mx, my, x + 276, y + 28, 6, 176)) { beginPackScrollbar((int) my); return true; }
            return super.mouseClicked(event, doubleClick);
        }
        if (inside(mx, my, x + 8, y + 28, 274, 14)) {
            int tab = (int) ((mx - x - 8) / 46);
            filter = Filter.values()[Math.max(0, Math.min(5, tab))]; scroll = 0; selected = null; return true;
        }
        if (inside(mx, my, x + 172, y + 46, 6, 90)) { beginContentScrollbar((int) my); return true; }
        if (inside(mx, my, x + 8, y + 46, 162, 90)) {
            int col = (int) ((mx - x - 8) / CELL), row = (int) ((my - y - 46) / CELL);
            int index = scroll * 9 + row * 9 + col;
            List<FormzContent.Entry> entries = contentEntries();
            if (index >= 0 && index < entries.size()) {
                selected = entries.get(index);
                RECENT.remove(selected.key()); RECENT.add(selected.key());
                while (RECENT.size() > 128) RECENT.remove(RECENT.iterator().next());
                if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) toggleFavorite();
                else if (event.button() == InputConstants.MOUSE_BUTTON_LEFT)
                    take(event.hasShiftDown() && selected.item() != null ? new ItemStack(selected.item()).getMaxStackSize() : 1);
            }
            return true;
        }
        int inventorySlot = inventorySlotAt(mx, my);
        if (inventorySlot >= 0 && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            clickInventorySlot(inventorySlot); return true;
        }
        if (!search.isMouseOver(mx, my)) setFocused(null);
        return super.mouseClicked(event, doubleClick);
    }

    private void beginContentScrollbar(int mouseY) {
        int maximum = maxScroll(); if (maximum == 0) return;
        int rows = Math.max(1, (contentEntries().size() + 8) / 9), thumb = Math.max(16, 90 * 5 / rows);
        int thumbY = top() + 46 + (90 - thumb) * scroll / maximum;
        if (mouseY >= thumbY && mouseY <= thumbY + thumb) { draggingScrollbar = true; dragOffset = mouseY - thumbY; }
        else { scroll = mouseY < thumbY ? Math.max(0, scroll - 5) : Math.min(maximum, scroll + 5); draggingScrollbar = true; dragOffset = thumb / 2; }
    }
    private void beginPackScrollbar(int mouseY) {
        int rows = (packs().size() + 1) / 2, maximum = Math.max(0, rows - 4); if (maximum == 0) return;
        int thumb = Math.max(18, 176 * 4 / rows), thumbY = top() + 28 + (176 - thumb) * scroll / maximum;
        draggingScrollbar = true; dragOffset = mouseY >= thumbY && mouseY <= thumbY + thumb ? mouseY - thumbY : thumb / 2;
        scroll = Math.max(0, Math.min(maximum, (mouseY - top() - 28 - dragOffset) * maximum / Math.max(1, 176 - thumb)));
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingScrollbar) {
            if (page == Page.CONTENT) {
                int maximum = maxScroll(), rows = Math.max(1, (contentEntries().size() + 8) / 9), thumb = Math.max(16, 90 * 5 / rows);
                scroll = Math.max(0, Math.min(maximum, (int) ((event.y() - top() - 46 - dragOffset) * maximum / (double) Math.max(1, 90 - thumb))));
            } else {
                int rows = (packs().size() + 1) / 2, maximum = Math.max(0, rows - 4), thumb = Math.max(18, 176 * 4 / Math.max(1, rows));
                scroll = Math.max(0, Math.min(maximum, (int) ((event.y() - top() - 28 - dragOffset) * maximum / (double) Math.max(1, 176 - thumb))));
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        draggingScrollbar = false;
        return super.mouseReleased(event);
    }
    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = scrollY > 0 ? -1 : 1;
        if (page == Page.CONTENT) scroll = Math.max(0, Math.min(maxScroll(), scroll + step));
        else {
            int max = Math.max(0, (packs().size() + 1) / 2 - 4);
            scroll = Math.max(0, Math.min(max, scroll + step));
        }
        return true;
    }

    private int inventorySlotAt(double mx, double my) {
        int x = left() + 8, y = top();
        for (int slot = 0; slot < 36; slot++) {
            int sy = slot < 9 ? y + 208 : y + 150 + (slot / 9 - 1) * CELL;
            if (inside(mx, my, x + slot % 9 * CELL, sy, CELL, CELL)) return slot;
        }
        return -1;
    }
    private void clickInventorySlot(int slot) {
        if (minecraft.player == null) return;
        Inventory inventory = minecraft.player.getInventory();
        if (slot < 9) inventory.setSelectedSlot(slot);
        if (moveSource < 0) { if (!inventory.getItem(slot).isEmpty()) moveSource = slot; return; }
        int from = moveSource; moveSource = -1; if (from == slot) return;
        if (minecraft.hasSingleplayerServer()) {
            var server = minecraft.getSingleplayerServer(); var playerId = minecraft.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                if (player != null) { move(player.getInventory(), from, slot); player.containerMenu.broadcastChanges(); }
            });
        } else if (minecraft.player.hasInfiniteMaterials()) {
            move(inventory, from, slot);
            for (int changed : new int[]{from, slot}) minecraft.gameMode.handleCreativeModeItemAdd(
                    inventory.getItem(changed), changed < 9 ? 36 + changed : changed);
        } else setStatus("Moving items in multiplayer requires Creative mode.");
    }
    private static void move(Inventory inventory, int from, int to) {
        ItemStack source = inventory.getItem(from).copy(), target = inventory.getItem(to).copy();
        if (source.isEmpty()) return;
        int merge = ItemStack.isSameItemSameComponents(source, target)
                ? Math.min(source.getCount(), target.getMaxStackSize() - target.getCount()) : 0;
        if (merge > 0) { target.grow(merge); source.shrink(merge); inventory.setItem(from, source); inventory.setItem(to, target); }
        else { inventory.setItem(from, target); inventory.setItem(to, source); }
    }

    private String ellipsis(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        String tail = "…", value = text;
        while (!value.isEmpty() && font.width(value + tail) > maxWidth) value = value.substring(0, value.length() - 1);
        return value + tail;
    }
    private void tooltip(GuiGraphicsExtractor g, String text, int mx, int my) {
        g.setTooltipForNextFrame(font, Component.literal(text), mx, my);
    }
    private static void buttonShell(GuiGraphicsExtractor g, int x, int y, int w, int h, String label) {
        slotBox(g, x, y, w, h, SLOT); g.text(net.minecraft.client.Minecraft.getInstance().font, label, x + 4, y + 4, WHITE, true);
    }
    private static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BORDER); g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, LIGHT); g.fill(x + 1, y + 1, x + 3, y + h - 2, LIGHT);
        g.fill(x + 2, y + h - 3, x + w - 1, y + h - 1, SHADOW); g.fill(x + w - 3, y + 2, x + w - 1, y + h - 1, SHADOW);
    }
    private static void slotBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, LIGHT); g.fill(x, y, x + w - 1, y + h - 1, SLOT_DARK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
    }
    private static boolean inside(double px, double py, int x, int y, int w, int h) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if (tutorialOpen && (event.key() == InputConstants.KEY_ESCAPE || event.key() == InputConstants.KEY_RETURN)) { tutorialOpen = false; return true; }
        if (event.key() == InputConstants.KEY_F1) { tutorialOpen = !tutorialOpen; return true; }
        if ((event.key() == InputConstants.KEY_ESCAPE || FormzClient.openMenuKey().matches(event)) && !tutorialOpen) { onClose(); return true; }
        return super.keyPressed(event);
    }
    @Override public void onClose() { super.onClose(); }
    @Override public boolean isPauseScreen() { return false; }
}
