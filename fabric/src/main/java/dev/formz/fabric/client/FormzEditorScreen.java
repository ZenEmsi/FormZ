package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.editor.FurnitureDraft;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;

/** Builds furniture from cubes without leaving the game. */
public final class FormzEditorScreen extends Screen {
    private static final int WIDTH = 312, HEIGHT = 240, VIEW = 128;
    private static final int[] STEPS = {1, 4, 16};
    private static final int PANEL = 0xFFC6C6C6, BORDER = 0xFF000000, VIEW_BACK = 0xFF2B2B2B, TEXT = 0xFF404040;

    // Kept while the game runs, so closing the screen never throws work away.
    private static FurnitureDraft draft = FurnitureDraft.create();

    private FurnitureDraft.Template template = FurnitureDraft.Template.CHAIR;
    private double yaw = 35;
    private Component status = Component.empty();
    private List<FurnitureDraft.Run> preview = List.of();
    private int previewRevision = -1;
    private double previewYaw;
    private Button templateButton, materialButton, sitButton, stepButton, seatToggle;
    private boolean seatMode;
    private int step = 1;

    public FormzEditorScreen() {
        super(Component.translatable("formz.editor.title"));
    }

    /** Continues with furniture that was saved earlier. */
    static void open(String id) throws FormzException {
        if (!id.equals(draft.id())) draft = FurnitureDraft.load(FormzContent.packDirectory(), id);
    }

    private int left() { return (width - WIDTH) / 2; }
    private int top() { return (height - HEIGHT) / 2; }

    @Override
    protected void init() {
        int x = left(), y = top(), r = x + 140;
        EditBox name = new EditBox(font, x + 6, y + 5, WIDTH - 12, 16, Component.translatable("formz.editor.name"));
        name.setMaxLength(48);
        name.setValue(draft.name());
        name.setResponder(draft::name);
        addRenderableWidget(name);

        button("<", x + 6, y + 156, 30, () -> yaw -= 30);
        button(">", x + 38, y + 156, 30, () -> yaw += 30);
        button(Component.translatable("formz.editor.undo"), x + 70, y + 156, 64, () -> {
            draft.undo();
            rebuildWidgets();
        });

        templateButton = button(templateLabel(), r, y + 24, 114, () -> {
            FurnitureDraft.Template[] all = FurnitureDraft.Template.values();
            template = all[(template.ordinal() + 1) % all.length];
            templateButton.setMessage(templateLabel());
        });
        button(Component.translatable("formz.editor.apply"), r + 116, y + 24, 50, () -> draft.apply(template));

        materialButton = null;
        sitButton = null;
        seatToggle = null;
        if (seatMode) {
            button("<", r, y + 44, 20, () -> draft.selectSeat(-1));
            button(">", r + 146, y + 44, 20, () -> draft.selectSeat(1));
            button(Component.translatable("formz.editor.add"), r, y + 64, 82, () -> draft.addSeat());
            button(Component.translatable("formz.editor.remove"), r + 84, y + 64, 82, () -> draft.removeSeat());
            for (int axis = 0; axis < 3; axis++) {
                int a = axis, rowY = y + 86 + axis * 18;
                button("-", r + 45, rowY, 16, () -> draft.moveSeat(a, -step / 16.0));
                button("+", r + 121, rowY, 16, () -> draft.moveSeat(a, step / 16.0));
            }
            seatToggle = button(seatLabel(), r, y + 142, 166, () -> draft.toggleSeat());
            sitButton = button(sitLabel(), r, y + 162, 166, () -> draft.toggleSitting());
        } else {
            button("<", r, y + 44, 20, () -> draft.select(-1));
            button(">", r + 146, y + 44, 20, () -> draft.select(1));
            button(Component.translatable("formz.editor.add"), r, y + 64, 54, () -> draft.addCube());
            button(Component.translatable("formz.editor.copy"), r + 56, y + 64, 54, () -> draft.duplicateCube());
            button(Component.translatable("formz.editor.remove"), r + 112, y + 64, 54, () -> draft.removeCube());
            for (int axis = 0; axis < 3; axis++) {
                int a = axis, rowY = y + 86 + axis * 18;
                button("-", r + 9, rowY, 16, () -> draft.move(a, -step));
                button("+", r + 61, rowY, 16, () -> draft.move(a, step));
                button("-", r + 98, rowY, 16, () -> draft.resize(a, -step));
                button("+", r + 150, rowY, 16, () -> draft.resize(a, step));
            }
            materialButton = button(materialLabel(), r, y + 142, 166, () -> draft.nextMaterial());
        }
        button(Component.translatable(seatMode ? "formz.editor.mode_cubes" : "formz.editor.mode_seats"),
                r, y + 184, 166, () -> {
                    seatMode = !seatMode;
                    rebuildWidgets();
                });

        // Size in blocks: each press adds one, back to 1 after the limit.
        String[] sides = {"formz.editor.width", "formz.editor.height", "formz.editor.depth"};
        for (int axis = 0; axis < 3; axis++) {
            int a = axis;
            button(Component.translatable(sides[a], draft.size3(a)), x + 6 + a * 43, y + 174, 42, () -> {
                draft.cycleSize(a);
                rebuildWidgets();
            });
        }
        stepButton = button(stepLabel(), x + 6, y + 192, 128, () -> {
            step = STEPS[step == 1 ? 1 : step == 4 ? 2 : 0];
        });

        button(Component.translatable("formz.editor.save"), x + 6, y + HEIGHT - 24, 150, this::save);
        button(Component.translatable("formz.editor.new"), x + 160, y + HEIGHT - 24, 70, () -> {
            draft = FurnitureDraft.create();
            name.setValue(draft.name());
            status = Component.empty();
        });
        button(Component.translatable("formz.editor.back"), x + 234, y + HEIGHT - 24, 72,
                () -> minecraft.gui.setScreen(new FormzScreen()));
    }

    private Button button(String label, int x, int y, int w, Runnable action) {
        return button(Component.literal(label), x, y, w, action);
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, b -> {
            action.run();
            refresh();
        }).bounds(x, y, w, 16).build());
    }

    private void refresh() {
        if (materialButton != null) materialButton.setMessage(materialLabel());
        if (sitButton != null) sitButton.setMessage(sitLabel());
        if (seatToggle != null) seatToggle.setMessage(seatLabel());
        if (stepButton != null) stepButton.setMessage(stepLabel());
    }

    private Component templateLabel() {
        return Component.translatable("formz.editor.template." + template.name().toLowerCase(Locale.ROOT));
    }

    private Component materialLabel() {
        String key = draft.material() == null ? "keep" : draft.material().name().toLowerCase(Locale.ROOT);
        return Component.translatable("formz.editor.material", Component.translatable("formz.editor.material." + key));
    }

    private Component sitLabel() {
        return Component.translatable(draft.sitting() ? "formz.editor.sit_on" : "formz.editor.sit_off");
    }

    private Component seatLabel() {
        return Component.translatable(draft.seatEnabled() ? "formz.editor.seat_on" : "formz.editor.seat_off");
    }

    private Component stepLabel() {
        return Component.translatable("formz.editor.step", step);
    }

    private void save() {
        if (!minecraft.hasSingleplayerServer()) {
            status = Component.translatable("formz.menu.reload_singleplayer");
            return;
        }
        try {
            draft.save(FormzContent.packDirectory());
            FormzContent.reload();
            minecraft.reloadResourcePacks();
            FormzScreen menu = new FormzScreen();
            menu.selectTab(FurnitureDraft.PACK_ID);
            minecraft.gui.setScreen(menu);
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            status = Component.literal(e.getMessage());
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        int x = left(), y = top(), r = x + 140;
        g.fill(x, y, x + WIDTH, y + HEIGHT, BORDER);
        g.fill(x + 1, y + 1, x + WIDTH - 1, y + HEIGHT - 1, PANEL);

        int vx = x + 6, vy = y + 24;
        g.fill(vx, vy, vx + VIEW, vy + VIEW, VIEW_BACK);
        if (previewRevision != draft.revision() || previewYaw != yaw || preview.isEmpty()) {
            previewRevision = draft.revision();
            previewYaw = yaw;
            preview = draft.preview(VIEW, VIEW, yaw);
        }
        for (FurnitureDraft.Run run : preview) {
            g.fill(vx + run.x(), vy + run.y(), vx + run.x() + run.length(), vy + run.y() + 1, run.argb());
        }

        String[] position = {"X", "Y", "Z"}, size = {"W", "H", "D"};
        if (seatMode) {
            centered(g, Component.translatable("formz.editor.seat", draft.selectedSeat() + 1, draft.seatCount()),
                    r + 83, y + 48);
            for (int axis = 0; axis < 3; axis++) {
                int ty = y + 90 + axis * 18;
                g.text(font, position[axis], r + 30, ty, TEXT, false);
                centered(g, Component.literal(number(draft.seat(axis) * 16)), r + 91, ty);
            }
        } else {
            centered(g, Component.translatable("formz.editor.cube", draft.selected() + 1, draft.count()), r + 83, y + 48);
            for (int axis = 0; axis < 3; axis++) {
                int ty = y + 90 + axis * 18;
                g.text(font, position[axis], r, ty, TEXT, false);
                centered(g, Component.literal(number(draft.from(axis))), r + 43, ty);
                g.text(font, size[axis], r + 89, ty, TEXT, false);
                centered(g, Component.literal(number(draft.size(axis))), r + 132, ty);
            }
        }
        g.text(font, font.plainSubstrByWidth(status.getString(), WIDTH - 12), x + 6, y + 210, 0xFFAA0000, false);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void centered(GuiGraphicsExtractor g, Component text, int x, int y) {
        g.text(font, text, x - font.width(text) / 2, y, TEXT, false);
    }

    private static String number(double value) {
        return value == Math.rint(value) ? Integer.toString((int) value) : String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
