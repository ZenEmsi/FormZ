package dev.formz.fabric.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.formz.core.FormzException;
import dev.formz.core.editor.FurnitureDraft;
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

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Dedicated FormZ content browser. Its list is independent of vanilla Creative Inventory tabs. */
public final class FormzScreen extends Screen {
    private static final int COLUMNS = 9, ROWS = 3, CELL = 18, SLOT_SIZE = 18;
    private static final int LEFT_WIDTH = 86, INFO_WIDTH = 116, WIDTH = LEFT_WIDTH + COLUMNS * CELL + INFO_WIDTH + 22, HEIGHT = 220;
    private static final int PANEL = 0xFFC6C6C6, BORDER = 0xFF000000, SLOT = 0xFF8B8B8B, HOVER = 0xFFC5C5C5;
    private static final int TEXT = 0xFF404040, MUTED = 0xFF555555, ACCENT = 0xFF2E5F2E;
    private static final int LIGHT = 0xFFFFFFFF, SHADOW = 0xFF555555, SLOT_DARK = 0xFF373737;
    private static final Set<String> FAVORITES = new LinkedHashSet<>();

    private enum Filter { ALL, FURNITURE, BLOCKS, ITEMS, PACKS, FAVORITES }
    private Filter filter = Filter.ALL;
    private String pack = "";
    private int scroll;
    private FormzContent.Entry selected;
    private EditBox search;
    private Component status = Component.empty();
    private long statusUntil;
    private String lastClickKey = "";
    private long lastClickAt;
    private long selectionPulseUntil;
    /** Inventory slot picked up for moving, or -1. */
    private int moveSource = -1;

    public FormzScreen() { super(Component.translatable("formz.menu.title")); }
    private int left() { return (width - WIDTH) / 2; }
    private int top() { return (height - HEIGHT) / 2; }
    private int gridX() { return left() + LEFT_WIDTH + 6; }
    private int gridY() { return top() + 31; }
    private int infoX() { return gridX() + COLUMNS * CELL + 5; }
    private int inventoryY() { return gridY() + ROWS * CELL + 17; }

    /** Compatibility helper used by client game tests and integrations. */
    public int[] cellCenter(int index) {
        return new int[]{gridX() + index % COLUMNS * CELL + CELL / 2,
                gridY() + index / COLUMNS * CELL + CELL / 2};
    }

    /** Selects a pack in the independent menu filter. */
    public void selectTab(String packId) {
        pack = packId == null ? "" : packId;
        filter = Filter.PACKS;
        scroll = 0;
        selected = null;
    }
    @Override protected void init() {
        search = new EditBox(font, gridX(), top() + 7, COLUMNS * CELL, 18, Component.translatable("formz.menu.search"));
        search.setHint(Component.translatable("formz.menu.search_hint"));
        search.setResponder(value -> { scroll = 0; selected = null; });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.reload"), b -> reload())
                .bounds(left() + 6, top() + HEIGHT - 24, LEFT_WIDTH - 12, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.editor"), b -> openEditor())
                .bounds(left() + 6, top() + HEIGHT - 46, LEFT_WIDTH - 12, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.favorite"), b -> toggleFavorite())
                .bounds(infoX(), top() + HEIGHT - 24, INFO_WIDTH, 18).build());
    }

    private Map<String, String> packs() {
        Map<String, String> names = new LinkedHashMap<>();
        FormzContent.entries().forEach(e -> names.putIfAbsent(e.packId(), e.packName()));
        return names;
    }

    private List<FormzContent.Entry> shown() {
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return FormzContent.entries().stream().filter(e -> {
            boolean type = switch (filter) {
                case ALL, PACKS -> true;
                case FURNITURE -> e.kind() == FormzContent.Kind.FURNITURE;
                case BLOCKS -> e.kind() == FormzContent.Kind.BLOCK;
                case ITEMS -> e.kind() == FormzContent.Kind.ITEM;
                case FAVORITES -> FAVORITES.contains(e.key());
            };
            boolean packMatch = pack.isEmpty() || e.packId().equals(pack);
            boolean query = q.isEmpty() || (e.name() + " " + e.id() + " " + e.packName()).toLowerCase(Locale.ROOT).contains(q);
            return type && packMatch && query;
        }).sorted(Comparator.comparing(FormzContent.Entry::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(FormzContent.Entry::key)).toList();
    }

    private boolean packList() { return filter == Filter.PACKS && pack.isEmpty(); }

    private List<Map.Entry<String, String>> shownPacks() {
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return packs().entrySet().stream()
                .filter(p -> (p.getKey() + " " + p.getValue()).toLowerCase(Locale.ROOT).contains(q)).toList();
    }

    private int maxScroll() {
        int rows = packList() ? shownPacks().size() : (shown().size() + COLUMNS - 1) / COLUMNS;
        return Math.max(0, rows - ROWS);
    }

    /** Edits the selected piece if the editor made it, otherwise continues the open draft. */
    private void openEditor() {
        try {
            if (selected != null && selected.packId().equals(FurnitureDraft.PACK_ID)
                    && selected.kind() == FormzContent.Kind.FURNITURE) {
                FormzEditorScreen.open(selected.id());
            }
            minecraft.gui.setScreen(new FormzEditorScreen());
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            setStatus(Component.literal(e.getMessage()));
        }
    }

    private void reload() {
        if (minecraft.level != null && !minecraft.hasSingleplayerServer()) {
            setStatus(Component.translatable("formz.menu.reload_singleplayer")); return;
        }
        setStatus(Component.translatable("formz.menu.reloading"));
        try {
            FormzContent.Report report = FormzContent.reload();
            selected = null; scroll = 0;
            minecraft.reloadResourcePacks();
            setStatus(Component.translatable("formz.menu.reloaded_full", report.packs(), report.entries(), report.errors(), report.unregistered()));
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            setStatus(Component.literal(e.getMessage()));
        }
    }
    private void setStatus(Component value) { status = value; statusUntil = System.currentTimeMillis() + 6000; }
    private void toggleFavorite() {
        if (selected == null) { setStatus(Component.translatable("formz.menu.select")); return; }
        if (!FAVORITES.add(selected.key())) FAVORITES.remove(selected.key());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int x = left(), y = top();
        panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.text(font, clipped(title.getString(), LEFT_WIDTH - 16), x + 8, y + 11, TEXT, false);
        graphics.text(font, clipped(Component.translatable("formz.menu.count", shown().size(), FormzContent.entries().size()).getString(), LEFT_WIDTH - 16), x + 8, y + 23, TEXT, false);

        String[] labels = {"All", "Furniture", "Blocks", "Items", "Packs", "Favorites"};
        Filter[] filters = Filter.values();
        for (int i = 0; i < filters.length; i++) {
            int ty = y + 35 + i * 20;
            boolean active = filter == filters[i];
            slotBox(graphics, x + 5, ty, LEFT_WIDTH - 10, 18, active ? HOVER : SLOT);
            graphics.text(font, clipped(Component.translatable("formz.menu.tab." + labels[i].toLowerCase(Locale.ROOT)).getString(), LEFT_WIDTH - 24), x + 10, ty + 5, 0xFFFFFFFF, true);
        }

        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        if (packList()) {
            List<Map.Entry<String, String>> list = shownPacks();
            for (int row = 0; row < ROWS && scroll + row < list.size(); row++) {
                int py = gridY() + row * CELL;
                slotBox(graphics, gridX(), py, COLUMNS * CELL - 1, SLOT_SIZE, SLOT);
                graphics.text(font, clipped(list.get(scroll + row).getValue(), COLUMNS * CELL - 8), gridX() + 4, py + 5, 0xFFFFFFFF, true);
            }
        }
        List<FormzContent.Entry> entries = packList() ? List.of() : shown();
        FormzContent.Entry hovered = null;
        for (int cell = 0; cell < COLUMNS * ROWS && !(filter == Filter.PACKS && pack.isEmpty()); cell++) {
            int cx = gridX() + cell % COLUMNS * CELL, cy = gridY() + cell / COLUMNS * CELL;
            int index = scroll * COLUMNS + cell;
            FormzContent.Entry entry = index < entries.size() ? entries.get(index) : null;
            boolean over = inside(mouseX, mouseY, cx, cy, SLOT_SIZE, SLOT_SIZE);
            boolean active = entry != null && selected != null && selected.key().equals(entry.key());
            int slotColor = over ? HOVER : active ? 0xFFA8C8A8 : SLOT;
            slotBox(graphics, cx, cy, SLOT_SIZE, SLOT_SIZE, slotColor);
            if (entry != null) {
                if (entry.item() != null) graphics.item(new ItemStack(entry.item()), cx + 1, cy + 1);
                else graphics.text(font, Component.literal(entry.kind() == FormzContent.Kind.ITEM ? "I" : "?"), cx + 6, cy + 5, 0xFFFFFFFF, true);
                if (over) hovered = entry;
            }
        }
        if (entries.isEmpty() && !(filter == Filter.PACKS && pack.isEmpty())) graphics.text(font, Component.translatable("formz.menu.empty_filtered"), gridX() + 4, gridY() + 6, TEXT, false);


        drawPlayerInventory(graphics);
        if (hovered != null && hovered.item() != null) graphics.setTooltipForNextFrame(font, new ItemStack(hovered.item()), mouseX, mouseY);

        slotBox(graphics, infoX(), y + 31, INFO_WIDTH, HEIGHT - 59, SLOT);
        drawDetails(graphics, selected, infoX() + 7, y + 40);
        if (System.currentTimeMillis() < statusUntil) graphics.text(font, clipped(status.getString(), COLUMNS * CELL), gridX(), y + HEIGHT - 12, TEXT, false);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void drawPlayerInventory(GuiGraphicsExtractor graphics) {
        if (minecraft.player == null) return;
        int x = gridX(), y = inventoryY();
        graphics.text(font, clipped(Component.translatable("formz.menu.inventory").getString(), COLUMNS * CELL), x, y - 10, TEXT, false);
        Inventory inventory = minecraft.player.getInventory();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int slot = 9 + row * 9 + col;
                drawInventorySlot(graphics, inventory.getItem(slot), slot, x + 1 + col * CELL, y + row * CELL);
            }
        }
        int hotbarY = y + 3 * CELL + 6;
        for (int col = 0; col < 9; col++) {
            drawInventorySlot(graphics, inventory.getItem(col), col, x + 1 + col * CELL, hotbarY);
        }
    }

    private void drawInventorySlot(GuiGraphicsExtractor graphics, ItemStack stack, int slot, int x, int y) {
        boolean held = minecraft.player != null && slot == minecraft.player.getInventory().getSelectedSlot();
        slotBox(graphics, x, y, SLOT_SIZE, SLOT_SIZE, slot == moveSource ? 0xFFA8C8A8 : held ? HOVER : SLOT);
        if (!stack.isEmpty()) {
            graphics.item(stack, x + 1, y + 1);
            graphics.itemDecorations(font, stack, x + 1, y + 1);
        }
    }
    private void drawDetails(GuiGraphicsExtractor g, FormzContent.Entry e, int x, int y) {
        if (e == null) {
            g.text(font, clipped(Component.translatable("formz.menu.select").getString(), INFO_WIDTH - 14), x, y, 0xFFFFFFFF, true);
            return;
        }
        int color = System.currentTimeMillis() < selectionPulseUntil ? ACCENT : TEXT;
        g.text(font, clipped(e.name(), INFO_WIDTH - 14), x, y, 0xFFFFFFFF, true);
        g.text(font, clipped(e.kind().name(), INFO_WIDTH - 14), x, y + 16, 0xFFFFFF55, true);
        g.text(font, clipped(e.packName(), INFO_WIDTH - 14), x, y + 31, 0xFFE0E0E0, true);
        g.text(font, clipped(e.key(), INFO_WIDTH - 14), x, y + 46, 0xFFE0E0E0, true);
        String description = e.description().isBlank()
                ? Component.translatable("formz.menu.no_description").getString() : e.description();
        int line = y + 65;
        for (String part : wrapPixels(description, INFO_WIDTH - 14, 3)) {
            g.text(font, part, x, line, 0xFFFFFFFF, true);
            line += 11;
        }
        if (!e.placeable()) g.text(font, clipped(Component.translatable("formz.menu.not_registered").getString(), INFO_WIDTH - 14), x, y + 112, 0xFFFFAA00, true);
        else if (FAVORITES.contains(e.key())) g.text(font, clipped(Component.translatable("formz.menu.favorited").getString(), INFO_WIDTH - 14), x, y + 112, 0xFF55FF55, true);
    }

    private String clipped(String text, int width) {
        return font.plainSubstrByWidth(text, Math.max(1, width));
    }

    private List<String> wrapPixels(String text, int width, int maxLines) {
        List<String> lines = new java.util.ArrayList<>();
        String remaining = text.trim();
        while (!remaining.isEmpty() && lines.size() < maxLines) {
            String line = font.plainSubstrByWidth(remaining, width);
            if (line.isEmpty()) break;
            if (line.length() < remaining.length()) {
                int cut = line.lastIndexOf(' ');
                if (cut > 0) line = line.substring(0, cut);
            }
            lines.add(line.trim());
            remaining = remaining.substring(Math.min(remaining.length(), line.length())).trim();
        }
        return lines;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y(); int x = left(), y = top();
        if (!search.isMouseOver(mx, my)) setFocused(null);
        int slot = inventorySlotAt(mx, my);
        if (slot >= 0 && isLeft(event)) { clickInventorySlot(slot); return true; }
        moveSource = -1;
        for (int i = 0; i < Filter.values().length; i++) if (inside(mx, my, x + 5, y + 35 + i * 20, LEFT_WIDTH - 10, 18)) {
            filter = Filter.values()[i]; pack = ""; scroll = 0; selected = null; return true;
        }
        if (packList() && inside(mx, my, gridX(), gridY(), COLUMNS * CELL, ROWS * CELL)) {
            int index = scroll + (int)(my - gridY()) / CELL;
            List<Map.Entry<String, String>> list = shownPacks();
            if (index < list.size() && isLeft(event)) {
                search.setValue("");
                selectTab(list.get(index).getKey());
            }
            return true;
        }
        if (inside(mx, my, gridX(), gridY(), COLUMNS * CELL, ROWS * CELL)) {
            int cell = (int)(my - gridY()) / CELL * COLUMNS + (int)(mx - gridX()) / CELL;
            List<FormzContent.Entry> entries = shown(); int index = scroll * COLUMNS + cell;
            if (index < entries.size() && isLeft(event)) {
                FormzContent.Entry clicked = entries.get(index);
                long now = System.currentTimeMillis();
                boolean repeated = doubleClick || (clicked.key().equals(lastClickKey) && now - lastClickAt <= 500);
                selected = clicked;
                selectionPulseUntil = now + 280;
                lastClickKey = clicked.key();
                lastClickAt = now;
                if (repeated) {
                    if (clicked.placeable()) give(new ItemStack(clicked.item()));
                    else setStatus(Component.translatable("formz.menu.not_placeable"));
                } else {
                    setStatus(Component.translatable("formz.menu.double_click_hint"));
                }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static boolean isLeft(MouseButtonEvent event) { return event.button() == InputConstants.MOUSE_BUTTON_LEFT; }

    /** Vanilla container panel: black frame, white top-left edge, dark bottom-right edge. */
    private static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BORDER);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, LIGHT);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, LIGHT);
        g.fill(x + 2, y + h - 3, x + w - 1, y + h - 1, SHADOW);
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 1, SHADOW);
    }

    /** Vanilla inset slot: dark top-left edge, white bottom-right edge. */
    private static void slotBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, LIGHT);
        g.fill(x, y, x + w - 1, y + h - 1, SLOT_DARK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, color);
    }

    private int inventorySlotAt(double mx, double my) {
        for (int slot = 0; slot < 36; slot++) {
            int row = slot < 9 ? 3 : slot / 9 - 1;
            int y = inventoryY() + row * CELL + (slot < 9 ? 6 : 0);
            if (inside(mx, my, gridX() + 1 + slot % 9 * CELL, y, SLOT_SIZE, SLOT_SIZE)) return slot;
        }
        return -1;
    }

    /** First click picks a stack (and holds it, if on the hotbar); second click moves, merges or swaps it. */
    private void clickInventorySlot(int slot) {
        if (minecraft.player == null) return;
        Inventory inventory = minecraft.player.getInventory();
        if (slot < 9) inventory.setSelectedSlot(slot);
        if (moveSource < 0) {
            if (!inventory.getItem(slot).isEmpty()) {
                moveSource = slot;
                setStatus(Component.translatable("formz.menu.move_hint"));
            }
            return;
        }
        int from = moveSource;
        moveSource = -1;
        if (from == slot) return;
        if (minecraft.hasSingleplayerServer()) {
            var server = minecraft.getSingleplayerServer();
            var playerId = minecraft.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                if (player == null) return;
                move(player.getInventory(), from, slot);
                player.containerMenu.broadcastChanges();
            });
            return;
        }
        if (!minecraft.player.hasInfiniteMaterials()) {
            setStatus(Component.translatable("formz.menu.move_creative_only"));
            return;
        }
        move(inventory, from, slot);
        for (int changed : new int[]{from, slot}) {
            minecraft.gameMode.handleCreativeModeItemAdd(inventory.getItem(changed), changed < 9 ? 36 + changed : changed);
        }
    }

    private static void move(Inventory inventory, int from, int to) {
        ItemStack source = inventory.getItem(from).copy(), target = inventory.getItem(to).copy();
        if (source.isEmpty()) return;
        int merged = ItemStack.isSameItemSameComponents(source, target)
                ? Math.min(source.getCount(), target.getMaxStackSize() - target.getCount()) : 0;
        if (merged > 0) {
            target.grow(merged);
            source.shrink(merged);
            inventory.setItem(from, source);
            inventory.setItem(to, target);
        } else {
            inventory.setItem(from, target);
            inventory.setItem(to, source);
        }
    }

    private void give(ItemStack source) {
        if (minecraft.player == null) {
            setStatus(Component.translatable("formz.menu.need_world"));
            return;
        }
        ItemStack stack = source.copy();
        stack.setCount(Math.min(stack.getMaxStackSize(), 64));
        if (minecraft.hasSingleplayerServer()) {
            var server = minecraft.getSingleplayerServer();
            var playerId = minecraft.player.getUUID();
            server.execute(() -> {
                var player = server.getPlayerList().getPlayer(playerId);
                boolean added = player != null && player.getInventory().add(stack);
                if (player != null) player.containerMenu.broadcastChanges();
                minecraft.execute(() -> setStatus(Component.translatable(
                        added ? "formz.menu.added_to_inventory" : "formz.menu.inventory_full")));
            });
            return;
        }
        if (!minecraft.player.hasInfiniteMaterials()) {
            setStatus(Component.translatable("formz.menu.creative_only"));
            return;
        }
        Inventory inventory = minecraft.player.getInventory();
        int target = -1;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, stack)
                    && existing.getCount() < existing.getMaxStackSize()) {
                target = slot;
                break;
            }
        }
        if (target < 0) for (int slot = 0; slot < 36; slot++) {
            if (inventory.getItem(slot).isEmpty()) { target = slot; break; }
        }
        if (target < 0) { setStatus(Component.translatable("formz.menu.inventory_full")); return; }
        ItemStack placed = inventory.getItem(target).copy();
        if (placed.isEmpty()) placed = stack;
        else placed.grow(Math.min(stack.getCount(), placed.getMaxStackSize() - placed.getCount()));
        inventory.setItem(target, placed);
        minecraft.gameMode.handleCreativeModeItemAdd(placed, target < 9 ? 36 + target : target);
        setStatus(Component.translatable("formz.menu.added_to_inventory"));
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = scrollY > 0 ? -1 : 1;
        scroll = Math.max(0, Math.min(scroll + step, maxScroll())); return true;
    }
    @Override public boolean keyPressed(KeyEvent event) { if (!search.isFocused() && FormzClient.openMenuKey().matches(event)) { onClose(); return true; } return super.keyPressed(event); }
    @Override public boolean isPauseScreen() { return false; }
    private static boolean inside(double px, double py, int x, int y, int w, int h) { return px >= x && py >= y && px < x + w && py < y + h; }
}
