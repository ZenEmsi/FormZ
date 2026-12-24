package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** FormZ's own inventory: one tab per pack, the pack contents, the hotbar and a reload button. */
public final class FormzScreen extends Screen {
    private static final int COLUMNS = 9;
    private static final int ROWS = 5;
    private static final int CELL = 18;
    private static final int TAB_WIDTH = 100;
    private static final int TAB_HEIGHT = 16;
    private static final int VISIBLE_TABS = 6;
    private static final int WIDTH = TAB_WIDTH + COLUMNS * CELL + 18;
    private static final int HEIGHT = 176;

    private static final int PANEL = 0xF0202830;
    private static final int BORDER = 0xFF6C7A8A;
    private static final int SLOT = 0xFF39434F;
    private static final int HOVER = 0xFF66788C;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int MUTED = 0xFFB8C2CC;

    private String tab = "";
    private int scroll;
    private int tabScroll;
    private Component status = Component.empty();

    public FormzScreen() {
        super(Component.translatable("formz.menu.title"));
    }

    private int left() {
        return (width - WIDTH) / 2;
    }

    private int top() {
        return (height - HEIGHT) / 2;
    }

    private int gridX() {
        return left() + TAB_WIDTH + 10;
    }

    private int gridY() {
        return top() + 24;
    }

    private int hotbarY() {
        return gridY() + ROWS * CELL + 6;
    }

    /** Screen position of the centre of a visible grid cell. */
    public int[] cellCenter(int index) {
        return new int[]{gridX() + index % COLUMNS * CELL + CELL / 2, gridY() + index / COLUMNS * CELL + CELL / 2};
    }

    /** Tab keys are pack IDs; the empty key is "everything". */
    private Map<String, Component> tabs() {
        Map<String, Component> tabs = new LinkedHashMap<>();
        tabs.put("", Component.translatable("formz.menu.all"));
        for (FormzContent.Entry e : FormzContent.entries()) {
            tabs.putIfAbsent(e.packId(), Component.literal(e.packName()));
        }
        return tabs;
    }

    private List<FormzContent.Entry> shown() {
        if (!tabs().containsKey(tab)) tab = "";
        return FormzContent.entries().stream().filter(e -> tab.isEmpty() || e.packId().equals(tab)).toList();
    }

    public void selectTab(String packId) {
        tab = packId;
        scroll = 0;
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.reload"), button -> reload())
                .bounds(left() + 6, top() + HEIGHT - 24, TAB_WIDTH - 4, 18).build());
    }

    private void reload() {
        if (minecraft.level != null && !minecraft.hasSingleplayerServer()) {
            status = Component.translatable("formz.menu.reload_singleplayer");
            return;
        }
        try {
            FormzContent.Report report = FormzContent.reload();
            status = Component.translatable("formz.menu.reloaded", report.packs(), report.entries(), report.errors());
            minecraft.reloadResourcePacks();
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            status = Component.literal(e.getMessage());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int x = left();
        int y = top();
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PANEL);
        graphics.outline(x, y, WIDTH, HEIGHT, BORDER);
        graphics.text(font, title, x + 8, y + 8, TEXT);

        int row = 0;
        int index = 0;
        for (Map.Entry<String, Component> t : tabs().entrySet()) {
            if (index++ < tabScroll || row >= VISIBLE_TABS) continue;
            int tabY = gridY() + row++ * TAB_HEIGHT;
            boolean selected = t.getKey().equals(tab);
            graphics.fill(x + 6, tabY, x + TAB_WIDTH + 2, tabY + TAB_HEIGHT - 1, selected ? HOVER : SLOT);
            graphics.text(font, font.plainSubstrByWidth(t.getValue().getString(), TAB_WIDTH - 12),
                    x + 10, tabY + 4, selected ? TEXT : MUTED);
        }

        List<FormzContent.Entry> entries = shown();
        scroll = Math.max(0, Math.min(scroll, maxScroll(entries.size())));
        ItemStack hovered = ItemStack.EMPTY;
        for (int cell = 0; cell < COLUMNS * ROWS; cell++) {
            int cx = gridX() + cell % COLUMNS * CELL;
            int cy = gridY() + cell / COLUMNS * CELL;
            boolean over = inside(mouseX, mouseY, cx, cy, CELL, CELL);
            graphics.fill(cx, cy, cx + CELL - 1, cy + CELL - 1, over ? HOVER : SLOT);
            int item = scroll * COLUMNS + cell;
            if (item < entries.size()) {
                ItemStack stack = new ItemStack(entries.get(item).item());
                graphics.item(stack, cx + 1, cy + 1);
                if (over) hovered = stack;
            }
        }
        if (minecraft.player != null) {
            for (int slot = 0; slot < COLUMNS; slot++) {
                int cx = gridX() + slot * CELL;
                boolean over = inside(mouseX, mouseY, cx, hotbarY(), CELL, CELL);
                graphics.fill(cx, hotbarY(), cx + CELL - 1, hotbarY() + CELL - 1, over ? HOVER : SLOT);
                ItemStack stack = minecraft.player.getInventory().getItem(slot);
                if (!stack.isEmpty()) {
                    graphics.item(stack, cx + 1, hotbarY() + 1);
                    graphics.itemDecorations(font, stack, cx + 1, hotbarY() + 1);
                    if (over) hovered = stack;
                }
            }
        }
        if (entries.isEmpty()) {
            graphics.text(font, Component.translatable("formz.menu.empty"), gridX() + 4, gridY() + 4, MUTED);
        }
        graphics.text(font, font.plainSubstrByWidth(status.getString(), COLUMNS * CELL), gridX(), y + HEIGHT - 19, MUTED);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        if (!hovered.isEmpty()) graphics.setTooltipForNextFrame(font, hovered, mouseX, mouseY);
    }

    private static int maxScroll(int count) {
        return Math.max(0, (count + COLUMNS - 1) / COLUMNS - ROWS);
    }

    private static boolean inside(double px, double py, int x, int y, int w, int h) {
        return px >= x && py >= y && px < x + w && py < y + h;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        int row = 0;
        int index = 0;
        for (String key : tabs().keySet()) {
            if (index++ < tabScroll || row >= VISIBLE_TABS) continue;
            if (inside(mx, my, left() + 6, gridY() + row++ * TAB_HEIGHT, TAB_WIDTH - 4, TAB_HEIGHT)) {
                selectTab(key);
                return true;
            }
        }
        if (inside(mx, my, gridX(), gridY(), COLUMNS * CELL, ROWS * CELL)) {
            int cell = (int) (my - gridY()) / CELL * COLUMNS + (int) (mx - gridX()) / CELL;
            List<FormzContent.Entry> entries = shown();
            int item = scroll * COLUMNS + cell;
            if (item < entries.size()) give(new ItemStack(entries.get(item).item()));
            return true;
        }
        // Right click empties a hotbar slot, in creative mode only.
        if (event.button() != 0 && inside(mx, my, gridX(), hotbarY(), COLUMNS * CELL, CELL)
                && minecraft.player != null && minecraft.player.hasInfiniteMaterials()) {
            put((int) (mx - gridX()) / CELL, ItemStack.EMPTY);
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void give(ItemStack stack) {
        if (minecraft.player == null) {
            status = Component.translatable("formz.menu.need_world");
            return;
        }
        if (!minecraft.player.hasInfiniteMaterials()) {
            status = Component.translatable("formz.menu.creative_only");
            return;
        }
        Inventory inventory = minecraft.player.getInventory();
        int target = inventory.getSelectedSlot();
        for (int slot = 0; slot < COLUMNS; slot++) {
            if (inventory.getItem(slot).isEmpty()) {
                target = slot;
                break;
            }
        }
        put(target, stack);
    }

    private void put(int hotbarSlot, ItemStack stack) {
        minecraft.player.getInventory().setItem(hotbarSlot, stack.copy());
        // The server's menu numbers the hotbar 36 to 44.
        minecraft.gameMode.handleCreativeModeItemAdd(stack, 36 + hotbarSlot);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = scrollY > 0 ? -1 : 1;
        if (mouseX < gridX()) {
            tabScroll = Math.max(0, Math.min(tabScroll + step, tabs().size() - VISIBLE_TABS));
        } else {
            scroll = Math.max(0, Math.min(scroll + step, maxScroll(shown().size())));
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (FormzClient.openMenuKey().matches(event)) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
