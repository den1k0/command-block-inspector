package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;
import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.screen.IdeScreen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.StructureBlockEditScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.StructureMode;

/**
 * Modern translucent Structure Block screen styled to match Command Block Inspector, featuring
 * live 3D bounding-box preview as you nudge X/Y/Z with steppers or scroll wheel, plus a dropdown
 * browser for saved {@code .nbt} structures.
 */
public final class StructureBlockIdeScreen extends Screen {
	private static final int PADDING = 12;
	private static final int HEADER_HEIGHT = 38;
	private static final int FOOTER_HEIGHT = 28;
	private static final int MAX_OFFSET = 48;
	private static final int MAX_SIZE = 48;

	private final StructureBlockEntity entity;
	private final BlockPos pos;

	private StructureMode mode;
	private String structureName;
	private String metaData;
	private int offsetX, offsetY, offsetZ;
	private int sizeX, sizeY, sizeZ;
	private Mirror mirror;
	private Rotation rotation;
	private boolean ignoreEntities;
	private boolean strict;
	private boolean showAir;
	private boolean showBoundingBox;
	private float integrity;
	private long seed;

	private int panelX, panelY, panelWidth, panelHeight;
	private int cursor;
	private int selectionAnchor;
	private long lastBlinkReset = System.currentTimeMillis();
	private boolean textFocused = true;
	private int focusedAxisIndex = -1;
	private String axisEditBuffer = "";
	private boolean axisReplaceOnType;
	private boolean awaitingServerSync;
	private Vec3i lastKnownServerSize;
	private BlockPos lastKnownServerOffset;

	// Structure .nbt picker dropdown
	private boolean browseOpen;
	private List<String> savedStructures = List.of();
	private int browseScroll;
	private Rect browsePopupRect;

	private final List<ButtonRect> buttons = new ArrayList<>();
	private final List<AxisBox> axisBoxes = new ArrayList<>();
	private Rect textFieldRect;
	private Rect integrityRect;

	private String statusToast;
	private long statusToastUntil;

	public StructureBlockIdeScreen(StructureBlockEntity entity) {
		super(Component.translatable("command_block_inspector.structure.title"));
		this.entity = entity;
		this.pos = entity.getBlockPos().immutable();
		this.mode = entity.getMode();
		this.structureName = entity.getStructureName() == null ? "" : entity.getStructureName();
		this.metaData = entity.getMetaData() == null ? "" : entity.getMetaData();
		BlockPos off = entity.getStructurePos();
		this.offsetX = off.getX();
		this.offsetY = off.getY();
		this.offsetZ = off.getZ();
		Vec3i sz = entity.getStructureSize();
		this.sizeX = sz.getX();
		this.sizeY = sz.getY();
		this.sizeZ = sz.getZ();
		this.mirror = entity.getMirror();
		this.rotation = entity.getRotation();
		this.ignoreEntities = entity.isIgnoreEntities();
		this.strict = entity.isStrict();
		this.showAir = entity.getShowAir();
		this.showBoundingBox = entity.getShowBoundingBox();
		this.integrity = entity.getIntegrity();
		this.seed = entity.getSeed();
		this.cursor = activeText().length();
		this.selectionAnchor = this.cursor;
		this.lastKnownServerSize = sz;
		this.lastKnownServerOffset = off;
	}

	/** Live 3D preview parameters read each frame by the level render event. */
	public BlockPos blockPos() {
		return pos;
	}

	public BlockPos previewOffset() {
		return new BlockPos(offsetX, offsetY, offsetZ);
	}

	public Vec3i previewSize() {
		return new Vec3i(sizeX, sizeY, sizeZ);
	}

	public Mirror previewMirror() {
		return mirror;
	}

	public Rotation previewRotation() {
		return rotation;
	}

	public StructureMode currentMode() {
		return mode;
	}

	private String activeText() {
		return mode == StructureMode.DATA ? metaData : structureName;
	}

	private void setActiveText(String value) {
		if (mode == StructureMode.DATA) {
			metaData = value;
		} else {
			structureName = value;
		}
	}

	@Override
	protected void init() {
		panelWidth = Math.min(440, this.width - 24);
		panelHeight = Math.min(266, this.height - 20);
		panelX = (this.width - panelWidth) / 2;
		panelY = (this.height - panelHeight) / 2;
		layoutUi();
		enableTextInput(true);
	}

	@Override
	public void added() {
		super.added();
		enableTextInput(true);
	}

	@Override
	public void removed() {
		enableTextInput(false);
		super.removed();
	}

	public boolean isInputCaptured() {
		return textFocused || focusedAxisIndex >= 0;
	}

	@Override
	public void tick() {
		super.tick();
		Vec3i serverSize = entity.getStructureSize();
		BlockPos serverOff = entity.getStructurePos();
		boolean sizeChanged = !serverSize.equals(lastKnownServerSize);
		boolean offChanged = !serverOff.equals(lastKnownServerOffset);
		if (sizeChanged || offChanged) {
			lastKnownServerSize = serverSize;
			lastKnownServerOffset = serverOff;
			if (awaitingServerSync || mode == StructureMode.LOAD) {
				sizeX = serverSize.getX();
				sizeY = serverSize.getY();
				sizeZ = serverSize.getZ();
				if (awaitingServerSync && mode == StructureMode.SAVE) {
					offsetX = serverOff.getX();
					offsetY = serverOff.getY();
					offsetZ = serverOff.getZ();
				}
				awaitingServerSync = false;
			}
		}
	}

	private void enableTextInput(boolean active) {
		if (this.minecraft != null) {
			// Pre-SDL3: no text input focus hook needed
		}
	}

	@Override
	public void renderBackground(GuiGraphics extractor, int mouseX, int mouseY, float partialTick) {
		// No opaque veil so the live 3D structure bounding box stays visible behind the card
	}

	private void layoutUi() {
		buttons.clear();
		axisBoxes.clear();
		textFieldRect = null;
		integrityRect = null;

		int ix = panelX + PADDING;
		int iw = panelWidth - PADDING * 2;

		// Header buttons (Vanilla + Config)
		int hBtnY = panelY + 10;
		int right = panelX + panelWidth - PADDING;
		right = addRightButton(right, hBtnY, 18,
				Component.translatable("command_block_inspector.ide.btn.config").getString(),
				CommandBlockTheme.COLOR_IMPULSE,
				() -> this.minecraft.setScreen(new IdeScreen(this)));
		addRightButton(right, hBtnY, 18,
				Component.translatable("command_block_inspector.ide.btn.vanilla").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				() -> this.minecraft.setScreen(new StructureBlockEditScreen(entity)));

		// Row 1: Mode tabs (SAVE / LOAD / CORNER / DATA)
		int y = panelY + HEADER_HEIGHT + 6;
		StructureMode[] modes = { StructureMode.SAVE, StructureMode.LOAD, StructureMode.CORNER, StructureMode.DATA };
		int tabGap = 4;
		int tabW = (iw - tabGap * 3) / 4;
		for (int i = 0; i < modes.length; i++) {
			StructureMode m = modes[i];
			boolean active = m == mode;
			int accent = active ? StructureHelper.COLOR_STRUCTURE : CommandBlockTheme.COLOR_NEUTRAL;
			buttons.add(new ButtonRect(ix + i * (tabW + tabGap), y, tabW, 18, shortModeLabel(m), accent, () -> {
				commitAxisEdit();
				mode = m;
				browseOpen = false;
				focusedAxisIndex = -1;
				textFocused = true;
				cursor = activeText().length();
				selectionAnchor = cursor;
				layoutUi();
			}, active));
		}
		y += 26;

		// Row 2: Structure Name / Data Tag input + Browse button (for SAVE / LOAD / CORNER)
		if (mode != StructureMode.DATA) {
			String browseLabel = Component.translatable("command_block_inspector.structure.browse").getString();
			int browseW = this.font.width(browseLabel) + 12;
			textFieldRect = new Rect(ix, y + 11, iw - browseW - 4, 18);
			buttons.add(new ButtonRect(ix + iw - browseW, y + 11, browseW, 18, browseLabel,
					CommandBlockTheme.COLOR_SYNTAX_RESOURCE, this::toggleBrowse, browseOpen));
		} else {
			textFieldRect = new Rect(ix, y + 11, iw, 18);
		}
		y += 36;

		// Mode-specific body
		if (mode == StructureMode.SAVE) {
			addAxisRow(ix, y, iw, true);
			y += 32;
			addAxisRow(ix, y, iw, false);
			y += 34;

			int halfW = (iw - 4) / 2;
			buttons.add(new ButtonRect(ix, y, halfW, 18,
					Component.translatable("command_block_inspector.structure.entities", boolLabel(!ignoreEntities)).getString(),
					!ignoreEntities ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF,
					() -> { ignoreEntities = !ignoreEntities; layoutUi(); }, false));
			buttons.add(new ButtonRect(ix + halfW + 4, y, iw - halfW - 4, 18,
					Component.translatable("command_block_inspector.structure.show_air", boolLabel(showAir)).getString(),
					showAir ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF,
					() -> { showAir = !showAir; layoutUi(); }, false));
			y += 24;

			buttons.add(new ButtonRect(ix, y, halfW, 18,
					Component.translatable("command_block_inspector.structure.detect").getString(),
					CommandBlockTheme.COLOR_GOLD,
					() -> sendAction(StructureBlockEntity.UpdateType.SCAN_AREA, false), false));
			buttons.add(new ButtonRect(ix + halfW + 4, y, iw - halfW - 4, 18,
					Component.translatable("command_block_inspector.structure.save").getString(),
					CommandBlockTheme.COLOR_CHAIN,
					() -> sendAction(StructureBlockEntity.UpdateType.SAVE_AREA, false), false));
		} else if (mode == StructureMode.LOAD) {
			addAxisRow(ix, y, iw, true);
			y += 32;

			// Rotation + Mirror row
			int halfW = (iw - 4) / 2;
			buttons.add(new ButtonRect(ix, y, halfW, 18,
					Component.translatable("command_block_inspector.structure.rotation", rotationLabel(rotation)).getString(),
					CommandBlockTheme.COLOR_IMPULSE,
					() -> { rotation = nextRotation(rotation); layoutUi(); }, false));
			buttons.add(new ButtonRect(ix + halfW + 4, y, iw - halfW - 4, 18,
					Component.translatable("command_block_inspector.structure.mirror", mirrorLabel(mirror)).getString(),
					CommandBlockTheme.COLOR_REPEAT,
					() -> { mirror = nextMirror(mirror); layoutUi(); }, false));
			y += 24;

			// Include Entities + Show Bounding Box
			buttons.add(new ButtonRect(ix, y, halfW, 18,
					Component.translatable("command_block_inspector.structure.entities", boolLabel(!ignoreEntities)).getString(),
					!ignoreEntities ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF,
					() -> { ignoreEntities = !ignoreEntities; layoutUi(); }, false));
			buttons.add(new ButtonRect(ix + halfW + 4, y, iw - halfW - 4, 18,
					Component.translatable("command_block_inspector.structure.bounding_box", boolLabel(showBoundingBox)).getString(),
					showBoundingBox ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF,
					() -> { showBoundingBox = !showBoundingBox; layoutUi(); }, false));
			y += 24;

			// Integrity (scrollable) + Load button
			integrityRect = new Rect(ix, y, halfW, 18);
			buttons.add(new ButtonRect(ix + halfW + 4, y, iw - halfW - 4, 18,
					Component.translatable("command_block_inspector.structure.load").getString(),
					CommandBlockTheme.COLOR_CHAIN,
					() -> sendAction(StructureBlockEntity.UpdateType.LOAD_AREA, false), false));
		}

		// Footer buttons (Done / Cancel)
		int fBtnY = panelY + panelHeight - FOOTER_HEIGHT + 5;
		int fRight = panelX + panelWidth - PADDING;
		fRight = addRightButton(fRight, fBtnY, 18,
				Component.translatable("gui.cancel").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				this::onClose);
		addRightButton(fRight, fBtnY, 18,
				Component.translatable("command_block_inspector.ide.btn.done").getString(),
				StructureHelper.COLOR_STRUCTURE,
				() -> sendAction(StructureBlockEntity.UpdateType.UPDATE_DATA, true));
	}

	private void addAxisRow(int x, int y, int w, boolean isOffset) {
		int gap = 6;
		int boxW = (w - gap * 2) / 3;
		int rowY = y + 11;
		axisBoxes.add(new AxisBox(x, rowY, boxW, 18, "X", CommandBlockTheme.COLOR_AXIS_X, isOffset, 0));
		axisBoxes.add(new AxisBox(x + boxW + gap, rowY, boxW, 18, "Y", CommandBlockTheme.COLOR_AXIS_Y, isOffset, 1));
		axisBoxes.add(new AxisBox(x + (boxW + gap) * 2, rowY, w - (boxW + gap) * 2, 18, "Z", CommandBlockTheme.COLOR_AXIS_Z, isOffset, 2));
	}

	private int addRightButton(int rightEdge, int y, int h, String label, int accent, Runnable action) {
		int w = this.font.width(label) + 12;
		int x = rightEdge - w;
		buttons.add(new ButtonRect(x, y, w, h, label, accent, action, false));
		return x - 4;
	}

	private void toggleBrowse() {
		browseOpen = !browseOpen;
		if (browseOpen) {
			savedStructures = StructureHelper.listSavedStructures(this.minecraft);
			browseScroll = 0;
		}
		layoutUi();
	}

	private void sendAction(StructureBlockEntity.UpdateType type, boolean closeAfter) {
		commitAxisEdit();
		if (this.minecraft == null) {
			return;
		}
		ClientPacketListener conn = this.minecraft.getConnection();
		if (conn == null) {
			return;
		}
		Vec3i effectiveSize = (mode == StructureMode.LOAD) ? entity.getStructureSize() : new Vec3i(sizeX, sizeY, sizeZ);
		if (type == StructureBlockEntity.UpdateType.SCAN_AREA || type == StructureBlockEntity.UpdateType.LOAD_AREA) {
			lastKnownServerSize = entity.getStructureSize();
			lastKnownServerOffset = entity.getStructurePos();
			awaitingServerSync = true;
		}
		conn.send(new ServerboundSetStructureBlockPacket(
				pos,
				type,
				mode,
				structureName,
				new BlockPos(offsetX, offsetY, offsetZ),
				effectiveSize,
				mirror,
				rotation,
				metaData,
				ignoreEntities,
				strict,
				showAir,
				showBoundingBox,
				integrity,
				seed));

		// Update client entity immediately for normal saves (let server sync update size/offset on SCAN/LOAD)
		entity.setMode(mode);
		entity.setStructureName(structureName);
		entity.setMetaData(metaData);
		if (type != StructureBlockEntity.UpdateType.SCAN_AREA) {
			entity.setStructurePos(new BlockPos(offsetX, offsetY, offsetZ));
		}
		if (type != StructureBlockEntity.UpdateType.SCAN_AREA && type != StructureBlockEntity.UpdateType.LOAD_AREA) {
			entity.setStructureSize(effectiveSize);
		}
		entity.setMirror(mirror);
		entity.setRotation(rotation);
		entity.setIgnoreEntities(ignoreEntities);
		entity.setShowAir(showAir);
		entity.setShowBoundingBox(showBoundingBox);
		entity.setIntegrity(integrity);

		if (closeAfter) {
			onClose();
		} else {
			String msgKey = switch (type) {
				case SAVE_AREA -> "command_block_inspector.structure.toast.saved";
				case LOAD_AREA -> "command_block_inspector.structure.toast.loaded";
				case SCAN_AREA -> "command_block_inspector.structure.toast.detected";
				default -> "command_block_inspector.ide.toast.applied_one";
			};
			statusToast = Component.translatable(msgKey).getString();
			statusToastUntil = System.currentTimeMillis() + 2400L;
		}
	}

	private int getAxisValue(boolean isOffset, int axis) {
		if (isOffset) {
			return switch (axis) { case 0 -> offsetX; case 1 -> offsetY; default -> offsetZ; };
		}
		return switch (axis) { case 0 -> sizeX; case 1 -> sizeY; default -> sizeZ; };
	}

	private void setAxisValue(boolean isOffset, int axis, int value) {
		if (isOffset) {
			int clamped = Math.clamp(value, -MAX_OFFSET, MAX_OFFSET);
			switch (axis) {
				case 0 -> offsetX = clamped;
				case 1 -> offsetY = clamped;
				default -> offsetZ = clamped;
			}
		} else {
			int clamped = Math.clamp(value, 0, MAX_SIZE);
			switch (axis) {
				case 0 -> sizeX = clamped;
				case 1 -> sizeY = clamped;
				default -> sizeZ = clamped;
			}
		}
	}

	private void focusAxis(int index) {
		commitAxisEdit();
		if (index >= 0 && index < axisBoxes.size()) {
			AxisBox box = axisBoxes.get(index);
			focusedAxisIndex = index;
			textFocused = false;
			axisEditBuffer = String.valueOf(getAxisValue(box.isOffset, box.axis));
			axisReplaceOnType = true;
			lastBlinkReset = System.currentTimeMillis();
		} else {
			focusedAxisIndex = -1;
			axisEditBuffer = "";
			axisReplaceOnType = false;
		}
	}

	private void commitAxisEdit() {
		if (focusedAxisIndex < 0 || focusedAxisIndex >= axisBoxes.size()) {
			focusedAxisIndex = -1;
			axisEditBuffer = "";
			axisReplaceOnType = false;
			return;
		}
		AxisBox box = axisBoxes.get(focusedAxisIndex);
		if (!axisEditBuffer.isEmpty() && !axisEditBuffer.equals("-")) {
			try {
				setAxisValue(box.isOffset, box.axis, Integer.parseInt(axisEditBuffer));
			} catch (NumberFormatException ignored) {
			}
		} else {
			setAxisValue(box.isOffset, box.axis, 0);
		}
		focusedAxisIndex = -1;
		axisEditBuffer = "";
		axisReplaceOnType = false;
	}

	private void applyLiveAxisBuffer() {
		if (focusedAxisIndex < 0 || focusedAxisIndex >= axisBoxes.size()) {
			return;
		}
		AxisBox box = axisBoxes.get(focusedAxisIndex);
		if (axisEditBuffer.isEmpty() || axisEditBuffer.equals("-")) {
			return;
		}
		try {
			int parsed = Integer.parseInt(axisEditBuffer);
			int clamped = box.isOffset ? Math.clamp(parsed, -MAX_OFFSET, MAX_OFFSET) : Math.clamp(parsed, 0, MAX_SIZE);
			setAxisValue(box.isOffset, box.axis, clamped);
			if (clamped != parsed) {
				axisEditBuffer = String.valueOf(clamped);
			}
		} catch (NumberFormatException ignored) {
		}
	}

	private void adjustAxis(boolean isOffset, int axis, int delta) {
		setAxisValue(isOffset, axis, getAxisValue(isOffset, axis) + delta);
	}

	@Override
	public void render(GuiGraphics extractor, int mouseX, int mouseY, float partialTick) {
		float opacity = Math.clamp(Config.get().ideOpacity, Config.MIN_OPACITY, Config.MAX_OPACITY);
		int bgAlpha = Math.round(255.0F * opacity);

		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, (bgAlpha << 24) | 0x101014);
		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + 2, StructureHelper.COLOR_STRUCTURE);
		extractor.fill(panelX, panelY + panelHeight - 1, panelX + panelWidth, panelY + panelHeight, CommandBlockTheme.COLOR_BORDER);

		// Header title & subtitle
		extractor.drawString(this.font, getTitle(), panelX + PADDING, panelY + 9, CommandBlockTheme.COLOR_TITLE);
		if (statusToast != null && System.currentTimeMillis() < statusToastUntil) {
			extractor.drawString(this.font, statusToast, panelX + PADDING, panelY + 21, CommandBlockTheme.COLOR_ON);
		} else {
			int cx = panelX + PADDING;
			int cy = panelY + 21;
			String sx = "X: " + pos.getX();
			String sy = "Y: " + pos.getY();
			String sz = "Z: " + pos.getZ();
			extractor.drawString(this.font, sx, cx, cy, CommandBlockTheme.COLOR_AXIS_X);
			cx += this.font.width(sx) + 6;
			extractor.drawString(this.font, sy, cx, cy, CommandBlockTheme.COLOR_AXIS_Y);
			cx += this.font.width(sy) + 6;
			extractor.drawString(this.font, sz, cx, cy, CommandBlockTheme.COLOR_AXIS_Z);
		}

		extractor.fill(panelX + PADDING, panelY + HEADER_HEIGHT - 2, panelX + panelWidth - PADDING, panelY + HEADER_HEIGHT - 1,
				CommandBlockTheme.COLOR_BORDER);

		// Text field label & box
		if (textFieldRect != null) {
			String fieldLabel = Component.translatable(mode == StructureMode.DATA
					? "command_block_inspector.structure.data_tag"
					: "command_block_inspector.structure.name").getString();
			extractor.drawString(this.font, fieldLabel, textFieldRect.x, textFieldRect.y - 10, CommandBlockTheme.COLOR_MUTED);
			renderTextField(extractor, textFieldRect);
		}

		// Axis stepper boxes (Relative Position / Size)
		boolean drewOffsetLabel = false;
		boolean drewSizeLabel = false;
		for (int i = 0; i < axisBoxes.size(); i++) {
			AxisBox box = axisBoxes.get(i);
			if (box.isOffset && !drewOffsetLabel) {
				drewOffsetLabel = true;
				extractor.drawString(this.font, Component.translatable("command_block_inspector.structure.offset").getString(),
						box.x, box.y - 10, CommandBlockTheme.COLOR_MUTED);
			} else if (!box.isOffset && !drewSizeLabel) {
				drewSizeLabel = true;
				extractor.drawString(this.font, Component.translatable("command_block_inspector.structure.size").getString(),
						box.x, box.y - 10, CommandBlockTheme.COLOR_MUTED);
			}
			renderAxisBox(extractor, box, i == focusedAxisIndex, mouseX, mouseY);
		}

		// Integrity stepper (LOAD mode)
		if (integrityRect != null) {
			boolean hovered = integrityRect.contains(mouseX, mouseY);
			extractor.fill(integrityRect.x, integrityRect.y, integrityRect.x + integrityRect.w, integrityRect.y + integrityRect.h,
					hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
			extractor.fill(integrityRect.x, integrityRect.y, integrityRect.x + 2, integrityRect.y + integrityRect.h, CommandBlockTheme.COLOR_GOLD);
			String label = Component.translatable("command_block_inspector.structure.integrity",
					String.format(Locale.ROOT, "%.2f", integrity)).getString();
			extractor.drawString(this.font, label, integrityRect.x + 7, integrityRect.y + 5, CommandBlockTheme.COLOR_LABEL);
		}

		// Buttons
		for (ButtonRect btn : buttons) {
			boolean hovered = btn.contains(mouseX, mouseY);
			int bg = btn.highlighted ? 0x38FFFFFF : (hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
			extractor.fill(btn.x, btn.y, btn.x + btn.w, btn.y + btn.h, bg);
			extractor.fill(btn.x, btn.y, btn.x + 2, btn.y + btn.h, btn.accent);
			int textY = btn.y + (btn.h - this.font.lineHeight) / 2 + 1;
			extractor.drawString(this.font, btn.label, btn.x + 7, textY, CommandBlockTheme.COLOR_LABEL);
		}

		// Footer divider & scroll hint
		int footerY = panelY + panelHeight - FOOTER_HEIGHT;
		extractor.fill(panelX + PADDING, footerY, panelX + panelWidth - PADDING, footerY + 1, CommandBlockTheme.COLOR_BORDER_SUBTLE);
		extractor.drawString(this.font, Component.translatable("command_block_inspector.structure.scroll_hint").getString(),
				panelX + PADDING, footerY + 10, CommandBlockTheme.COLOR_FOOTER);

		// Structure .nbt browse dropdown
		if (browseOpen && textFieldRect != null) {
			renderBrowseDropdown(extractor, mouseX, mouseY);
		}
	}

	private void renderTextField(GuiGraphics extractor, Rect rect) {
		extractor.fill(rect.x, rect.y, rect.x + rect.w, rect.y + rect.h, 0xE60A0A0E);
		int border = textFocused ? StructureHelper.COLOR_STRUCTURE : CommandBlockTheme.COLOR_BORDER_SUBTLE;
		extractor.fill(rect.x, rect.y, rect.x + rect.w, rect.y + 1, border);
		extractor.fill(rect.x, rect.y + rect.h - 1, rect.x + rect.w, rect.y + rect.h, border);
		extractor.fill(rect.x, rect.y, rect.x + 1, rect.y + rect.h, border);
		extractor.fill(rect.x + rect.w - 1, rect.y, rect.x + rect.w, rect.y + rect.h, border);

		String text = activeText();
		int selS = Math.min(cursor, selectionAnchor);
		int selE = Math.max(cursor, selectionAnchor);
		if (textFocused && selS < selE && !text.isEmpty()) {
			int sx1 = rect.x + 5 + this.font.width(text.substring(0, Math.min(selS, text.length())));
			int sx2 = Math.min(rect.x + rect.w - 4, rect.x + 5 + this.font.width(text.substring(0, Math.min(selE, text.length()))));
			extractor.fill(sx1, rect.y + 3, sx2, rect.y + rect.h - 3, 0x55D66BFF);
		}

		String fitted = this.font.plainSubstrByWidth(text, rect.w - 10);
		extractor.drawString(this.font, fitted, rect.x + 5, rect.y + 5, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);

		if (textFocused && ((System.currentTimeMillis() - lastBlinkReset) / 500L) % 2L == 0L) {
			int c = Math.clamp(cursor, 0, text.length());
			int cx = Math.min(rect.x + rect.w - 4, rect.x + 5 + this.font.width(text.substring(0, c)));
			extractor.fill(cx, rect.y + 3, cx + 1, rect.y + rect.h - 3, 0xFFFFFFFF);
		}
	}

	private void renderAxisBox(GuiGraphics extractor, AxisBox box, boolean focused, int mouseX, int mouseY) {
		boolean hovered = box.contains(mouseX, mouseY);
		extractor.fill(box.x, box.y, box.x + box.w, box.y + box.h,
				focused ? 0xE60A0A0E : (hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG));
		extractor.fill(box.x, box.y, box.x + 2, box.y + box.h, box.color);
		if (focused) {
			extractor.fill(box.x, box.y, box.x + box.w, box.y + 1, box.color);
			extractor.fill(box.x, box.y + box.h - 1, box.x + box.w, box.y + box.h, box.color);
			extractor.fill(box.x + box.w - 1, box.y, box.x + box.w, box.y + box.h, box.color);
		}

		int minusX = box.x + box.w - 30;
		int plusX = box.x + box.w - 15;
		boolean minusHover = mouseX >= minusX && mouseX < minusX + 14 && mouseY >= box.y && mouseY < box.y + box.h;
		boolean plusHover = mouseX >= plusX && mouseX < plusX + 14 && mouseY >= box.y && mouseY < box.y + box.h;

		extractor.fill(minusX, box.y + 2, minusX + 13, box.y + box.h - 2, minusHover ? 0x48FFFFFF : 0x20FFFFFF);
		extractor.fill(plusX, box.y + 2, plusX + 13, box.y + box.h - 2, plusHover ? 0x48FFFFFF : 0x20FFFFFF);
		extractor.drawString(this.font, "-", minusX + 4, box.y + 5, CommandBlockTheme.COLOR_LABEL);
		extractor.drawString(this.font, "+", plusX + 4, box.y + 5, CommandBlockTheme.COLOR_LABEL);

		String prefix = box.label + ": ";
		String numText = focused ? axisEditBuffer : String.valueOf(getAxisValue(box.isOffset, box.axis));
		int numX = box.x + 6 + this.font.width(prefix);
		if (focused && axisReplaceOnType && !numText.isEmpty()) {
			int selW = this.font.width(numText);
			extractor.fill(numX - 1, box.y + 3, Math.min(minusX - 2, numX + selW + 1), box.y + box.h - 3, 0x44FFFFFF);
		}
		extractor.drawString(this.font, prefix + numText, box.x + 6, box.y + 5, box.color);
		if (focused && ((System.currentTimeMillis() - lastBlinkReset) / 500L) % 2L == 0L) {
			int cx = Math.min(minusX - 3, numX + this.font.width(numText));
			extractor.fill(cx, box.y + 3, cx + 1, box.y + box.h - 3, 0xFFFFFFFF);
		}
	}

	private void renderBrowseDropdown(GuiGraphics extractor, int mouseX, int mouseY) {
		extractor.nextStratum();
		int maxVisible = 6;
		int rowH = 14;
		int count = Math.max(1, Math.min(maxVisible, savedStructures.size()));
		int bx = textFieldRect.x;
		int by = textFieldRect.y + textFieldRect.h + 2;
		int bw = panelWidth - PADDING * 2;
		int bh = count * rowH + 4;
		browsePopupRect = new Rect(bx, by, bw, bh);

		extractor.fill(bx, by, bx + bw, by + bh, 0xF4101014);
		extractor.fill(bx, by, bx + 2, by + bh, CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		extractor.fill(bx, by, bx + bw, by + 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(bx, by + bh - 1, bx + bw, by + bh, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(bx + bw - 1, by, bx + bw, by + bh, CommandBlockTheme.COLOR_BORDER);

		if (savedStructures.isEmpty()) {
			extractor.drawString(this.font, Component.translatable("command_block_inspector.structure.none_found").getString(),
					bx + 7, by + 4, CommandBlockTheme.COLOR_MUTED);
			return;
		}

		for (int i = 0; i < count; i++) {
			int idx = browseScroll + i;
			String id = savedStructures.get(idx);
			int ry = by + 2 + i * rowH;
			boolean hover = mouseX >= bx + 2 && mouseX < bx + bw - 1 && mouseY >= ry && mouseY < ry + rowH;
			if (hover) {
				extractor.fill(bx + 2, ry, bx + bw - 1, ry + rowH, 0x38FFFFFF);
			}
			String fitted = this.font.plainSubstrByWidth(id, bw - 14);
			extractor.drawString(this.font, fitted, bx + 7, ry + 3,
					hover ? CommandBlockTheme.COLOR_GOLD : CommandBlockTheme.COLOR_SYNTAX_RESOURCE);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		if (browseOpen && browsePopupRect != null) {
			if (browsePopupRect.contains(mx, my) && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
				int row = (int) ((my - (browsePopupRect.y + 2)) / 14);
				int idx = browseScroll + row;
				if (idx >= 0 && idx < savedStructures.size()) {
					structureName = savedStructures.get(idx);
					cursor = structureName.length();
					selectionAnchor = cursor;
					browseOpen = false;
					playClick(1.15F);
					layoutUi();
				}
				return true;
			}
			browseOpen = false;
			layoutUi();
		}

		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			for (ButtonRect btn : buttons) {
				if (btn.contains(mx, my)) {
					playClick(1.0F);
					btn.action.run();
					return true;
				}
			}

			if (textFieldRect != null && textFieldRect.contains(mx, my)) {
				commitAxisEdit();
				textFocused = true;
				String text = activeText();
				int relX = (int) Math.round(mx - (textFieldRect.x + 5));
				int pos = 0;
				if (relX > 0 && !text.isEmpty()) {
					String prefix = this.font.plainSubstrByWidth(text, relX);
					pos = prefix.length();
				}
				cursor = Math.clamp(pos, 0, text.length());
				if (!event.hasShiftDown()) {
					selectionAnchor = cursor;
				}
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}

			int step = event.hasShiftDown() ? 4 : 1;
			for (int i = 0; i < axisBoxes.size(); i++) {
				AxisBox box = axisBoxes.get(i);
				if (!box.contains(mx, my)) {
					continue;
				}
				int minusX = box.x + box.w - 30;
				int plusX = box.x + box.w - 15;
				if (mx >= minusX && mx < minusX + 14) {
					commitAxisEdit();
					adjustAxis(box.isOffset, box.axis, -step);
					playClick(0.95F);
					return true;
				}
				if (mx >= plusX && mx < plusX + 14) {
					commitAxisEdit();
					adjustAxis(box.isOffset, box.axis, step);
					playClick(1.15F);
					return true;
				}
				focusAxis(i);
				return true;
			}

			if (integrityRect != null && integrityRect.contains(mx, my)) {
				integrity = integrity <= 0.1F ? 1.0F : Math.round((integrity - 0.1F) * 100.0F) / 100.0F;
				playClick(1.05F);
				return true;
			}
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (browseOpen && browsePopupRect != null && browsePopupRect.contains(mouseX, mouseY)) {
			int maxS = Math.max(0, savedStructures.size() - 6);
			browseScroll = Math.clamp(browseScroll - (int) Math.signum(scrollY), 0, maxS);
			return true;
		}

		boolean shift = InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_LSHIFT)
				|| InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_RSHIFT);
		int step = (shift ? 4 : 1) * (scrollY > 0 ? 1 : -1);

		for (int i = 0; i < axisBoxes.size(); i++) {
			AxisBox box = axisBoxes.get(i);
			if (box.contains(mouseX, mouseY)) {
				if (focusedAxisIndex == i) {
					commitAxisEdit();
				}
				adjustAxis(box.isOffset, box.axis, step);
				return true;
			}
		}

		if (integrityRect != null && integrityRect.contains(mouseX, mouseY)) {
			float delta = (shift ? 0.1F : 0.05F) * (scrollY > 0 ? 1.0F : -1.0F);
			integrity = Math.round(Math.clamp(integrity + delta, 0.0F, 1.0F) * 100.0F) / 100.0F;
			return true;
		}

		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key == InputConstants.KEY_ESCAPE) {
			if (browseOpen) {
				browseOpen = false;
				layoutUi();
			} else if (focusedAxisIndex >= 0) {
				commitAxisEdit();
			} else {
				onClose();
			}
			return true;
		}

		if (focusedAxisIndex >= 0 && focusedAxisIndex < axisBoxes.size()) {
			if (key == InputConstants.KEY_TAB) {
				int delta = event.hasShiftDown() ? -1 : 1;
				int next = Math.floorMod(focusedAxisIndex + delta, axisBoxes.size());
				focusAxis(next);
				return true;
			}
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				commitAxisEdit();
				return true;
			}
			if (key == InputConstants.KEY_BACKSPACE) {
				if (axisReplaceOnType) {
					axisEditBuffer = "";
					axisReplaceOnType = false;
				} else if (!axisEditBuffer.isEmpty()) {
					axisEditBuffer = axisEditBuffer.substring(0, axisEditBuffer.length() - 1);
				}
				applyLiveAxisBuffer();
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
				AxisBox box = axisBoxes.get(focusedAxisIndex);
				int delta = (key == InputConstants.KEY_UP ? 1 : -1) * (event.hasShiftDown() ? 4 : 1);
				adjustAxis(box.isOffset, box.axis, delta);
				axisEditBuffer = String.valueOf(getAxisValue(box.isOffset, box.axis));
				axisReplaceOnType = false;
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			return true;
		}

		if (textFocused && textFieldRect != null) {
			String text = activeText();
			boolean shift = event.hasShiftDown();

			if (event.isSelectAll()) {
				selectionAnchor = 0;
				cursor = text.length();
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (event.isCopy()) {
				int s = Math.min(cursor, selectionAnchor);
				int e = Math.max(cursor, selectionAnchor);
				if (s < e && this.minecraft != null) {
					this.minecraft.keyboardHandler.setClipboard(text.substring(s, e));
				}
				return true;
			}
			if (event.isCut()) {
				int s = Math.min(cursor, selectionAnchor);
				int e = Math.max(cursor, selectionAnchor);
				if (s < e && this.minecraft != null) {
					this.minecraft.keyboardHandler.setClipboard(text.substring(s, e));
					deleteSelection();
				}
				return true;
			}
			if (event.isPaste() && this.minecraft != null) {
				String clip = this.minecraft.keyboardHandler.getClipboard();
				if (clip != null && !clip.isEmpty()) {
					insertText(clip.replace('\n', ' ').replace('\r', ' '));
				}
				return true;
			}
			if (key == InputConstants.KEY_LEFT) {
				cursor = (!shift && cursor != selectionAnchor) ? Math.min(cursor, selectionAnchor) : Math.max(0, cursor - 1);
				if (!shift) selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (key == InputConstants.KEY_RIGHT) {
				cursor = (!shift && cursor != selectionAnchor) ? Math.max(cursor, selectionAnchor) : Math.min(text.length(), cursor + 1);
				if (!shift) selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (key == InputConstants.KEY_HOME) {
				cursor = 0;
				if (!shift) selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (key == InputConstants.KEY_END) {
				cursor = text.length();
				if (!shift) selectionAnchor = cursor;
				lastBlinkReset = System.currentTimeMillis();
				return true;
			}
			if (key == InputConstants.KEY_BACKSPACE) {
				if (cursor != selectionAnchor) {
					deleteSelection();
				} else if (cursor > 0) {
					setActiveText(text.substring(0, cursor - 1) + text.substring(cursor));
					cursor--;
					selectionAnchor = cursor;
					lastBlinkReset = System.currentTimeMillis();
				}
				return true;
			}
			if (key == InputConstants.KEY_DELETE) {
				if (cursor != selectionAnchor) {
					deleteSelection();
				} else if (cursor < text.length()) {
					setActiveText(text.substring(0, cursor) + text.substring(cursor + 1));
					selectionAnchor = cursor;
					lastBlinkReset = System.currentTimeMillis();
				}
				return true;
			}
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				sendAction(StructureBlockEntity.UpdateType.UPDATE_DATA, true);
				return true;
			}
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (focusedAxisIndex >= 0 && focusedAxisIndex < axisBoxes.size()) {
			String s = event.codepointAsString();
			if (s.length() == 1) {
				char ch = s.charAt(0);
				AxisBox box = axisBoxes.get(focusedAxisIndex);
				if (ch >= '0' && ch <= '9') {
					if (axisReplaceOnType) {
						axisEditBuffer = String.valueOf(ch);
						axisReplaceOnType = false;
					} else if (axisEditBuffer.length() < 4) {
						axisEditBuffer = axisEditBuffer.equals("0") ? String.valueOf(ch) : axisEditBuffer + ch;
					}
					applyLiveAxisBuffer();
					lastBlinkReset = System.currentTimeMillis();
					return true;
				}
				if (ch == '-' && box.isOffset) {
					if (axisReplaceOnType || axisEditBuffer.isEmpty()) {
						axisEditBuffer = "-";
						axisReplaceOnType = false;
					} else if (axisEditBuffer.startsWith("-")) {
						axisEditBuffer = axisEditBuffer.substring(1);
					} else {
						axisEditBuffer = "-" + axisEditBuffer;
					}
					applyLiveAxisBuffer();
					lastBlinkReset = System.currentTimeMillis();
					return true;
				}
			}
			return true;
		}
		if (textFocused && textFieldRect != null && event.isAllowedChatCharacter()) {
			insertText(event.codepointAsString());
			return true;
		}
		return super.charTyped(event);
	}

	private void deleteSelection() {
		String text = activeText();
		int s = Math.min(cursor, selectionAnchor);
		int e = Math.max(cursor, selectionAnchor);
		if (s < e) {
			setActiveText(text.substring(0, s) + text.substring(e));
			cursor = s;
			selectionAnchor = s;
			lastBlinkReset = System.currentTimeMillis();
		}
	}

	private void insertText(String s) {
		deleteSelection();
		String text = activeText();
		if (text.length() + s.length() > 128) {
			return;
		}
		setActiveText(text.substring(0, cursor) + s + text.substring(cursor));
		cursor += s.length();
		selectionAnchor = cursor;
		lastBlinkReset = System.currentTimeMillis();
	}

	private void playClick(float pitch) {
		if (this.minecraft != null) {
			this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.25F));
		}
	}

	private static String shortModeLabel(StructureMode m) {
		return switch (m) {
			case SAVE -> "Save";
			case LOAD -> "Load";
			case CORNER -> "Corner";
			case DATA -> "Data";
		};
	}

	private static String boolLabel(boolean value) {
		return Component.translatable(value ? "command_block_inspector.true" : "command_block_inspector.false").getString();
	}

	private static Rotation nextRotation(Rotation r) {
		return switch (r) {
			case NONE -> Rotation.CLOCKWISE_90;
			case CLOCKWISE_90 -> Rotation.CLOCKWISE_180;
			case CLOCKWISE_180 -> Rotation.COUNTERCLOCKWISE_90;
			case COUNTERCLOCKWISE_90 -> Rotation.NONE;
		};
	}

	private static String rotationLabel(Rotation r) {
		return switch (r) {
			case NONE -> "0°";
			case CLOCKWISE_90 -> "90°";
			case CLOCKWISE_180 -> "180°";
			case COUNTERCLOCKWISE_90 -> "270°";
		};
	}

	private static Mirror nextMirror(Mirror m) {
		return switch (m) {
			case NONE -> Mirror.LEFT_RIGHT;
			case LEFT_RIGHT -> Mirror.FRONT_BACK;
			case FRONT_BACK -> Mirror.NONE;
		};
	}

	private static String mirrorLabel(Mirror m) {
		return switch (m) {
			case NONE -> "None";
			case LEFT_RIGHT -> "Left-Right";
			case FRONT_BACK -> "Front-Back";
		};
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	private record Rect(int x, int y, int w, int h) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private record ButtonRect(int x, int y, int w, int h, String label, int accent, Runnable action, boolean highlighted) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private record AxisBox(int x, int y, int w, int h, String label, int color, boolean isOffset, int axis) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}
}
