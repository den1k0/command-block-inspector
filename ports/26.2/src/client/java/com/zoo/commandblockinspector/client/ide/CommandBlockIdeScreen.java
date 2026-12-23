package com.zoo.commandblockinspector.client.ide;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;
import com.zoo.commandblockinspector.client.CommandBlockTheme;
import com.zoo.commandblockinspector.client.config.Config;
import com.zoo.commandblockinspector.client.config.screen.IdeScreen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CommandBlockEditScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

/**
 * Compact multi-block Command Block IDE styled to match Command Block Inspector's dark translucent
 * cards, 2 px variant accent stripes, axis-coloured coordinates and syntax highlighting.
 */
public final class CommandBlockIdeScreen extends Screen {
	private static final int PADDING = 10;
	private static final int HEADER_HEIGHT = 38;
	private static final int FIND_BAR_HEIGHT = 24;
	private static final int FOOTER_HEIGHT = 28;
	private static final int CARD_GAP = 3;
	private static final int BLOCK_PAD_X = 5;
	private static final int BLOCK_PAD_Y = 3;
	private static final int ICON_SIZE = 16;
	private static final int CHIP_SIZE = 14;
	private static final int SCROLLBAR_WIDTH = 4;

	private static final Direction[] ROTATION_ORDER = {
			Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN
	};

	private final BlockPos initialPos;
	private final List<BlockEntry> entries = new ArrayList<>();
	private final List<ButtonRect> headerButtons = new ArrayList<>();
	private final List<ButtonRect> footerButtons = new ArrayList<>();
	private RgbPickerPopup rgbPicker;
	private int rgbButtonX;
	private ExportChainPopup exportPopup;
	private int exportButtonRightX;
	private SnippetPopup snippetPopup;
	private int snippetButtonRightX;

	private int focusedIndex;
	private int panelX;
	private int panelY;
	private int panelWidth;
	private int panelHeight;
	private int listX;
	private int listY;
	private int listWidth;
	private int listHeight;
	private int scrollOffset;
	private int maxScroll;
	private boolean draggingVScroll;
	private double vScrollDragStartMouseY;
	private int vScrollDragStartOffset;

	private String statusToast;
	private long statusToastUntil;

	// Tracks a newly requested chain block so it appears in the IDE as soon as the server places it
	private BlockPos pendingAppendPos;
	private int pendingAppendTicks;
	private int pendingInsertAfterIndex = -1;

	// Silent packet reset for one-shot Run on a Needs-Redstone block (zero chat spam)
	private BlockEntry pendingRunResetEntry;
	private int pendingRunResetTicks;
	private static int suppressRunEchoCount;
	private static long suppressRunEchoUntil;

	public static boolean consumeRunEchoSuppression() {
		if (suppressRunEchoCount > 0 && System.currentTimeMillis() < suppressRunEchoUntil) {
			suppressRunEchoCount--;
			return true;
		}
		suppressRunEchoCount = 0;
		return false;
	}

	// Search & Replace across the whole chain
	private boolean findBarOpen;
	private int findFocusField = -1; // -1 = none (editor focused), 0 = find, 1 = replace
	private String findQuery = "";
	private String replaceQuery = "";
	private Rect findInputRect;
	private Rect replaceInputRect;
	private final List<ButtonRect> findBarButtons = new ArrayList<>();

	private boolean initialized;

	public CommandBlockIdeScreen(CommandBlockEntity origin) {
		super(Component.translatable("command_block_inspector.ide.title"));
		this.initialPos = origin.getBlockPos().immutable();
	}

	@Override
	protected void init() {
		panelWidth = Math.min(this.width - 20, Math.max(680, Math.round(this.width * 0.84F)));
		panelHeight = Math.max(160, this.height - 16);
		panelX = (this.width - panelWidth) / 2;
		panelY = (this.height - panelHeight) / 2;

		listX = panelX + PADDING;
		updateListViewport();

		if (rgbPicker == null) {
			rgbPicker = new RgbPickerPopup(
					this.font,
					this::insertRgbIntoFocused,
					value -> showToast(Component.translatable("command_block_inspector.ide.rgb.copied", value).getString()),
					() -> playClick(1.15F));
		}

		if (exportPopup == null) {
			exportPopup = new ExportChainPopup(
					this.font,
					this::buildMcFunctionExport,
					this::showToast,
					() -> playClick(1.15F));
		}

		if (snippetPopup == null) {
			snippetPopup = new SnippetPopup(
					this.font,
					this::insertSnippetIntoFocused,
					() -> entries.isEmpty() ? "" : entries.get(focusedIndex).editor.getValue(),
					this::showToast);
		}

		if (!initialized) {
			initialized = true;
			populateChain();
			scrollToEntry(focusedIndex);
		} else {
			refreshAfterConfig();
		}

		layoutChromeButtons();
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
		return !entries.isEmpty();
	}

	private void enableTextInput(boolean active) {
		if (this.minecraft != null) {
			this.minecraft.onTextInputFocusChange(this, active);
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		// Intentionally skip vanilla's opaque dark screen veil so Config#ideOpacity genuinely
		// controls how see-through the IDE panel is.
	}

	private void populateChain() {
		entries.clear();
		ClientLevel level = this.minecraft.level;
		if (level == null) {
			return;
		}

		List<BlockPos> chain = ChainDiscoverer.discoverChain(level, initialPos);
		focusedIndex = 0;

		for (int i = 0; i < chain.size(); i++) {
			BlockPos pos = chain.get(i);
			if (level.getBlockEntity(pos) instanceof CommandBlockEntity entity) {
				BlockEntry entry = createEntry(entity);
				entries.add(entry);
				if (pos.equals(initialPos)) {
					focusedIndex = entries.size() - 1;
				}
			}
		}

		if (!entries.isEmpty()) {
			focusEntry(focusedIndex);
		}
		layoutEntries();
	}

	/**
	 * Re-applies config changes immediately after returning from the IDE config screen, while
	 * keeping any unsaved edits.
	 */
	private void refreshAfterConfig() {
		ClientLevel level = this.minecraft == null ? null : this.minecraft.level;
		if (level != null) {
			BlockPos previouslyFocused = entries.isEmpty() ? initialPos : entries.get(focusedIndex).pos;
			Map<BlockPos, BlockEntry> existing = new HashMap<>();
			for (BlockEntry entry : entries) {
				existing.put(entry.pos, entry);
			}

			List<BlockPos> chain = ChainDiscoverer.discoverChain(level, initialPos);
			entries.clear();
			focusedIndex = 0;

			for (BlockPos pos : chain) {
				BlockEntry kept = existing.get(pos);
				if (kept != null) {
					entries.add(kept);
				} else if (level.getBlockEntity(pos) instanceof CommandBlockEntity entity) {
					entries.add(createEntry(entity));
				}
				if (pos.equals(previouslyFocused) && !entries.isEmpty()) {
					focusedIndex = entries.size() - 1;
				}
			}
		}

		if (!Config.get().ideAutocomplete) {
			for (BlockEntry entry : entries) {
				entry.editor.closeSuggestions();
			}
		}

		if (!Config.get().ideAdvancedMode && findBarOpen) {
			findBarOpen = false;
			findFocusField = -1;
			updateListViewport();
		}

		if (!entries.isEmpty()) {
			focusEntry(focusedIndex);
		}
		layoutEntries();
	}

	private BlockEntry createEntry(CommandBlockEntity entity) {
		BlockEntry entry = new BlockEntry(entity.getBlockPos().immutable(), this.font);
		entry.loadFromEntity(entity, this.minecraft.level, true);
		return entry;
	}

	public BlockPos focusedBlockPos() {
		return entries.isEmpty() ? null : entries.get(focusedIndex).pos;
	}

	public int focusedBlockColor() {
		return focusedAccent();
	}

	public Direction focusedBlockFacing() {
		return entries.isEmpty() ? null : entries.get(focusedIndex).facing;
	}

	public String focusedBlockCommand() {
		return entries.isEmpty() ? null : entries.get(focusedIndex).editor.getValue();
	}

	private String buildMcFunctionExport() {
		StringBuilder sb = new StringBuilder();
		sb.append("# Exported from Command Block IDE (").append(entries.size()).append(" blocks)\n");
		for (int i = 0; i < entries.size(); i++) {
			BlockEntry e = entries.get(i);
			String cmd = CommandLayoutStore.collapseCommand(e.editor.getValue()).trim();
			if (cmd.startsWith("/")) {
				cmd = cmd.substring(1).trim();
			}
			if (cmd.isEmpty()) {
				continue;
			}
			if (e.conditional) {
				sb.append("# [Conditional] Block #").append(i + 1).append('\n');
			}
			sb.append(cmd).append('\n');
		}
		return sb.toString();
	}

	private void toggleExportPopup() {
		if (exportPopup == null) {
			return;
		}
		if (rgbPicker != null) {
			rgbPicker.close();
		}
		if (snippetPopup != null) {
			snippetPopup.close();
		}
		exportPopup.toggle(exportButtonRightX, panelY + 28, this.width, this.height);
		if (exportPopup.isOpen()) {
			findFocusField = -1;
			unfocusAllEditors();
		} else if (!entries.isEmpty()) {
			entries.get(focusedIndex).editor.setFocused(true);
		}
	}

	private void toggleSnippetPopup() {
		if (snippetPopup == null) {
			return;
		}
		if (rgbPicker != null) {
			rgbPicker.close();
		}
		if (exportPopup != null) {
			exportPopup.close();
		}
		snippetPopup.toggle(snippetButtonRightX, panelY + 28, this.width, this.height);
	}

	private void insertSnippetIntoFocused(String snippet) {
		if (entries.isEmpty() || snippet == null || snippet.isEmpty()) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		focused.editor.setFocused(true);
		focused.editor.insertAtCursor(snippet);
		focused.dirty = true;
		layoutEntries();
	}

	private void focusEntry(int index) {
		if (entries.isEmpty()) {
			return;
		}
		focusedIndex = Math.clamp(index, 0, entries.size() - 1);
		findFocusField = -1;
		for (int i = 0; i < entries.size(); i++) {
			entries.get(i).editor.setFocused(i == focusedIndex);
		}
		layoutEntries();
		layoutChromeButtons();
		enableTextInput(true);
	}

	private void unfocusAllEditors() {
		for (BlockEntry entry : entries) {
			entry.editor.setFocused(false);
		}
	}

	public void onBlockEntityUpdated(BlockPos pos) {
		ClientLevel level = this.minecraft == null ? null : this.minecraft.level;
		if (level == null) {
			return;
		}

		for (BlockEntry entry : entries) {
			if (entry.pos.equals(pos) && level.getBlockEntity(pos) instanceof CommandBlockEntity entity) {
				if (!entry.dirty) {
					entry.loadFromEntity(entity, level, false);
					layoutEntries();
				} else {
					entry.powered = entity.isPowered() || level.hasNeighborSignal(pos);
					Component out = entity.getCommandBlock().getLastOutput();
					entry.lastOutput = out == null ? "" : out.getString().trim();
					layoutEntries();
				}
				return;
			}
		}
	}

	@Override
	public void tick() {
		super.tick();

		if (pendingAppendPos != null && this.minecraft != null && this.minecraft.level != null) {
			pendingAppendTicks--;
			if (this.minecraft.level.getBlockEntity(pendingAppendPos) instanceof CommandBlockEntity entity) {
				BlockPos addedPos = pendingAppendPos;
				int insertAfter = pendingInsertAfterIndex;
				pendingAppendPos = null;
				pendingInsertAfterIndex = -1;
				boolean alreadyPresent = entries.stream().anyMatch(e -> e.pos.equals(addedPos));
				if (!alreadyPresent) {
					BlockEntry added = createEntry(entity);
					entries.add(added);
					if (insertAfter >= 0 && insertAfter < entries.size() - 1) {
						// Shift commands/flags down by 1 so the fresh empty slot lands right after insertAfter
						for (int i = entries.size() - 1; i > insertAfter + 1; i--) {
							copyBlockPayload(entries.get(i - 1), entries.get(i));
						}
						BlockEntry slot = entries.get(insertAfter + 1);
						slot.editor.setValueWithUndo("");
						slot.conditional = false;
						slot.automatic = true;
						slot.trackOutput = true;
						slot.dirty = true;
						focusEntry(insertAfter + 1);
						scrollToEntry(insertAfter + 1);
						showToast(Component.translatable("command_block_inspector.ide.toast.inserted").getString());
					} else {
						focusEntry(entries.size() - 1);
						scrollToEntry(entries.size() - 1);
						showToast(Component.translatable("command_block_inspector.chain.added").getString());
					}
				}
			} else if (pendingAppendTicks <= 0) {
				pendingAppendPos = null;
				pendingInsertAfterIndex = -1;
			}
		}

		if (pendingRunResetEntry != null && this.minecraft != null) {
			pendingRunResetTicks--;
			if (pendingRunResetTicks <= 0) {
				BlockEntry entry = pendingRunResetEntry;
				pendingRunResetEntry = null;
				ClientPacketListener connection = this.minecraft.getConnection();
				if (connection != null && this.minecraft.player != null) {
					String cmd = CommandLayoutStore.collapseCommand(entry.editor.getValue());
					if (this.minecraft.player.canUseGameMasterBlocks()) {
						connection.send(new ServerboundSetCommandBlockPacket(
								entry.pos, cmd, entry.mode, entry.trackOutput, entry.conditional, false));
					} else {
						connection.sendCommand(String.format(
								Locale.ROOT,
								"data merge block %d %d %d {auto:0b}",
								entry.pos.getX(), entry.pos.getY(), entry.pos.getZ()));
					}
				}
			}
		}
	}

	private void updateListViewport() {
		int extraTop = findBarOpen ? FIND_BAR_HEIGHT + 2 : 0;
		listY = panelY + HEADER_HEIGHT + 3 + extraTop;
		listWidth = panelWidth - PADDING * 2 - SCROLLBAR_WIDTH - 4;
		listHeight = Math.max(40, panelHeight - HEADER_HEIGHT - FOOTER_HEIGHT - 6 - extraTop);
	}

	private void layoutChromeButtons() {
		headerButtons.clear();
		footerButtons.clear();

		// Header right-aligned compact buttons
		int hBtnY = panelY + 10;
		int hBtnH = 18;
		int right = panelX + panelWidth - PADDING;

		right = addRightButton(headerButtons, right, hBtnY, hBtnH,
				Component.translatable("command_block_inspector.ide.btn.config").getString(),
				CommandBlockTheme.COLOR_IMPULSE,
				() -> this.minecraft.gui.setScreen(new IdeScreen(this)));

		if (this.minecraft != null && this.minecraft.player != null && this.minecraft.player.canUseGameMasterBlocks()) {
			right = addRightButton(headerButtons, right, hBtnY, hBtnH,
					Component.translatable("command_block_inspector.ide.btn.vanilla").getString(),
					CommandBlockTheme.COLOR_NEUTRAL,
					this::openVanillaScreen);
		}

		boolean advanced = Config.get().ideAdvancedMode;

		if (advanced) {
			right = addRightButton(headerButtons, right, hBtnY, hBtnH,
					Component.translatable("command_block_inspector.ide.btn.format").getString(),
					CommandBlockTheme.COLOR_REPEAT,
					this::formatFocused);
		}

		right = addRightButton(headerButtons, right, hBtnY, hBtnH,
				Component.translatable("command_block_inspector.ide.btn.add_chain").getString(),
				CommandBlockTheme.COLOR_CHAIN,
				this::appendChainBlock);

		if (advanced) {
			snippetButtonRightX = right;
			right = addRightButton(headerButtons, right, hBtnY, hBtnH,
					Component.translatable("command_block_inspector.ide.btn.snippets").getString(),
					CommandBlockTheme.COLOR_SYNTAX_RESOURCE,
					this::toggleSnippetPopup);

			exportButtonRightX = right;
			right = addRightButton(headerButtons, right, hBtnY, hBtnH,
					Component.translatable("command_block_inspector.ide.btn.export").getString(),
					CommandBlockTheme.COLOR_SYNTAX_RESOURCE,
					this::toggleExportPopup);

			addRightButton(headerButtons, right, hBtnY, hBtnH,
					Component.translatable("command_block_inspector.ide.btn.find").getString(),
					CommandBlockTheme.COLOR_GOLD,
					this::toggleFindBar);
		}

		layoutFindBar();

		// Footer left-aligned navigation buttons (Prev / Next)
		int fBtnY = panelY + panelHeight - FOOTER_HEIGHT + 5;
		int fBtnH = 18;
		int fLeft = panelX + PADDING;

		fLeft = addLeftButton(footerButtons, fLeft, fBtnY, fBtnH,
				Component.translatable("command_block_inspector.ide.btn.prev").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				this::focusPrevious);

		fLeft = addLeftButton(footerButtons, fLeft, fBtnY, fBtnH,
				Component.translatable("command_block_inspector.ide.btn.next").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				this::focusNext);

		// Compute centered middle group (Run / Rotate / RGB)
		boolean showRun = !entries.isEmpty() && canRunFocused();
		boolean showRotate = !entries.isEmpty() && entries.get(focusedIndex).mode == CommandBlockEntity.Mode.SEQUENCE;
		String runLabel = Component.translatable("command_block_inspector.ide.btn.run").getString();
		int runW = showRun ? this.font.width(runLabel) + 12 : 0;
		String rotateLabel = null;
		int rotateW = 0;
		if (showRotate) {
			Direction facing = entries.get(focusedIndex).facing;
			String dirName = facing != null
					? Component.translatable("command_block_inspector.facing." + facing.getName()).getString()
					: "?";
			rotateLabel = Component.translatable("command_block_inspector.ide.btn.rotate", dirName).getString();
			rotateW = this.font.width(rotateLabel) + 12;
		}
		String rgbLabel = Component.translatable("command_block_inspector.ide.btn.rgb").getString();
		int rgbW = this.font.width(rgbLabel) + 12;
		int midTotalW = (showRun ? runW + 4 : 0) + (showRotate ? rotateW + 4 : 0) + rgbW;
		int midStartX = panelX + (panelWidth - midTotalW) / 2;

		int midX = midStartX;
		if (advanced) {
			// Chain reorder/edit group (▲ / ▼ / Ins / Del) centred cleanly between Prev/Next and middle group
			String insLabel = Component.translatable("command_block_inspector.ide.btn.insert").getString();
			String delLabel = Component.translatable("command_block_inspector.ide.btn.delete").getString();
			int editGroupW = 18 + 4 + 18 + 4 + (this.font.width(insLabel) + 12) + 4 + (this.font.width(delLabel) + 12);
			int editStartX = Math.max(fLeft + 10, fLeft + ((midStartX - fLeft) - editGroupW) / 2);
			int ex = editStartX;

			ex = addLeftButton(footerButtons, ex, fBtnY, fBtnH,
					"\u0001UP",
					CommandBlockTheme.COLOR_DETAIL,
					() -> moveFocused(-1));

			ex = addLeftButton(footerButtons, ex, fBtnY, fBtnH,
					"\u0001DOWN",
					CommandBlockTheme.COLOR_DETAIL,
					() -> moveFocused(1));

			ex = addLeftButton(footerButtons, ex, fBtnY, fBtnH,
					insLabel,
					CommandBlockTheme.COLOR_CHAIN,
					this::insertAfterFocused);

			addLeftButton(footerButtons, ex, fBtnY, fBtnH,
					delLabel,
					CommandBlockTheme.COLOR_OFF,
					this::deleteFocused);

			midX = Math.max(midStartX, editStartX + editGroupW + 10);
		}

		if (showRun) {
			midX = addLeftButton(footerButtons, midX, fBtnY, fBtnH,
					runLabel,
					CommandBlockTheme.COLOR_ON,
					this::runFocusedOnce);
		}

		if (showRotate) {
			midX = addLeftButton(footerButtons, midX, fBtnY, fBtnH,
					rotateLabel,
					CommandBlockTheme.COLOR_CHAIN,
					this::rotateFocusedChain);
		}

		rgbButtonX = midX;
		int rgbAccent = rgbPicker != null ? rgbPicker.argb() : CommandBlockTheme.COLOR_IMPULSE;
		addLeftButton(footerButtons, midX, fBtnY, fBtnH,
				rgbLabel,
				rgbAccent,
				this::toggleRgbPicker);

		if (rgbPicker != null) {
			rgbPicker.positionAbove(rgbButtonX, panelY + panelHeight - FOOTER_HEIGHT, this.width, this.height);
		}

		// Footer right-aligned save/close buttons (Done applies all changes automatically)
		int fRight = panelX + panelWidth - PADDING;

		fRight = addRightButton(footerButtons, fRight, fBtnY, fBtnH,
				Component.translatable("gui.cancel").getString(),
				CommandBlockTheme.COLOR_NEUTRAL,
				this::onClose);

		addRightButton(footerButtons, fRight, fBtnY, fBtnH,
				Component.translatable("command_block_inspector.ide.btn.done").getString(),
				CommandBlockTheme.COLOR_IMPULSE,
				this::applyAllAndClose);
	}

	private int addLeftButton(List<ButtonRect> list, int leftEdge, int y, int h, String label, int accent, Runnable action) {
		int w = (label.equals("\u0001UP") || label.equals("\u0001DOWN")) ? 18 : this.font.width(label) + 12;
		list.add(new ButtonRect(leftEdge, y, w, h, label, accent, action));
		return leftEdge + w + 4;
	}

	private int addRightButton(List<ButtonRect> list, int rightEdge, int y, int h, String label, int accent, Runnable action) {
		int w = this.font.width(label) + 12;
		int x = rightEdge - w;
		list.add(new ButtonRect(x, y, w, h, label, accent, action));
		return x - 4;
	}

	private void focusPrevious() {
		if (entries.isEmpty()) {
			return;
		}
		int prev = Math.floorMod(focusedIndex - 1, entries.size());
		focusEntry(prev);
		scrollToEntry(prev);
	}

	private void focusNext() {
		if (entries.isEmpty()) {
			return;
		}
		int next = Math.floorMod(focusedIndex + 1, entries.size());
		focusEntry(next);
		scrollToEntry(next);
	}

	private void rotateFocusedChain() {
		if (entries.isEmpty() || this.minecraft == null || this.minecraft.level == null) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		if (focused.mode != CommandBlockEntity.Mode.SEQUENCE) {
			return;
		}
		int idx = 0;
		for (int i = 0; i < ROTATION_ORDER.length; i++) {
			if (ROTATION_ORDER[i] == focused.facing) {
				idx = i;
				break;
			}
		}
		focused.facing = ROTATION_ORDER[(idx + 1) % ROTATION_ORDER.length];

		// Immediately persist the rotated block so the world and chain stay in sync
		String rawText = focused.editor.getValue();
		String collapsed = CommandLayoutStore.collapseCommand(rawText);
		CommandLayoutStore.saveLayout(focused.pos, rawText);
		if (CommandBlockWriter.write(
				this.minecraft,
				focused.pos,
				collapsed,
				focused.mode,
				focused.trackOutput,
				focused.conditional,
				focused.automatic,
				focused.originalMode,
				focused.originalConditional,
				focused.facing,
				focused.originalFacing)) {
			focused.originalMode = focused.mode;
			focused.originalConditional = focused.conditional;
			focused.originalFacing = focused.facing;
			focused.dirty = false;
		} else {
			focused.dirty = true;
		}

		// Immediately trim anything that was ahead along the old direction and attach any chain
		// blocks now lying along the new facing direction.
		ClientLevel level = this.minecraft.level;
		Map<BlockPos, BlockEntry> previousEntries = new HashMap<>();
		for (BlockEntry entry : entries) {
			previousEntries.put(entry.pos, entry);
		}

		List<BlockEntry> updated = new ArrayList<>(entries.subList(0, focusedIndex + 1));
		Set<BlockPos> visited = new HashSet<>();
		for (BlockEntry kept : updated) {
			visited.add(kept.pos);
		}

		List<BlockPos> newAhead = ChainDiscoverer.discoverForward(level, focused.pos.relative(focused.facing), visited);
		for (BlockPos pos : newAhead) {
			BlockEntry existing = previousEntries.get(pos);
			if (existing != null) {
				updated.add(existing);
			} else if (level.getBlockEntity(pos) instanceof CommandBlockEntity entity) {
				updated.add(createEntry(entity));
			}
		}

		entries.clear();
		entries.addAll(updated);
		layoutEntries();
		layoutChromeButtons();
		String dirName = Component.translatable("command_block_inspector.facing." + focused.facing.getName()).getString();
		showToast(Component.translatable("command_block_inspector.facing", dirName).getString());
	}

	private void toggleRgbPicker() {
		if (rgbPicker == null) {
			return;
		}
		rgbPicker.positionAbove(rgbButtonX, panelY + panelHeight - FOOTER_HEIGHT, this.width, this.height);
		rgbPicker.toggle();
	}

	private void toggleFindBar() {
		findBarOpen = !findBarOpen;
		if (findBarOpen) {
			findFocusField = 0;
			unfocusAllEditors();
		} else {
			findFocusField = -1;
			if (!entries.isEmpty()) {
				entries.get(focusedIndex).editor.setFocused(true);
			}
		}
		updateListViewport();
		layoutFindBar();
		layoutEntries();
		enableTextInput(true);
	}

	private void layoutFindBar() {
		findBarButtons.clear();
		if (!findBarOpen) {
			findInputRect = null;
			replaceInputRect = null;
			return;
		}
		int barY = panelY + HEADER_HEIGHT + 2;
		int barH = FIND_BAR_HEIGHT - 4;
		int right = panelX + panelWidth - PADDING;

		right = addRightButton(findBarButtons, right, barY + 1, barH - 2, "X", CommandBlockTheme.COLOR_NEUTRAL, this::toggleFindBar);
		right = addRightButton(findBarButtons, right, barY + 1, barH - 2,
				Component.translatable("command_block_inspector.ide.find.replace_all").getString(),
				CommandBlockTheme.COLOR_IMPULSE,
				this::replaceAllMatches);
		right = addRightButton(findBarButtons, right, barY + 1, barH - 2,
				Component.translatable("command_block_inspector.ide.find.replace").getString(),
				CommandBlockTheme.COLOR_CHAIN,
				this::replaceInFocused);
		right = addRightButton(findBarButtons, right, barY + 1, barH - 2, ">", CommandBlockTheme.COLOR_GOLD, () -> jumpToMatch(1));
		right = addRightButton(findBarButtons, right, barY + 1, barH - 2, "<", CommandBlockTheme.COLOR_GOLD, () -> jumpToMatch(-1));

		int avail = Math.max(80, right - (panelX + PADDING) - 6);
		int fieldW = Math.max(40, (avail - 6) / 2);
		int fx = panelX + PADDING;
		findInputRect = new Rect(fx, barY + 1, fieldW, barH - 2);
		replaceInputRect = new Rect(fx + fieldW + 6, barY + 1, fieldW, barH - 2);
	}

	private void jumpToMatch(int dir) {
		if (findQuery.isEmpty() || entries.isEmpty()) {
			return;
		}
		String needle = findQuery.toLowerCase(Locale.ROOT);
		int n = entries.size();
		for (int step = 1; step <= n; step++) {
			int idx = Math.floorMod(focusedIndex + dir * step, n);
			String val = entries.get(idx).editor.getValue();
			int matchPos = val.toLowerCase(Locale.ROOT).indexOf(needle);
			if (matchPos >= 0) {
				focusEntry(idx);
				entries.get(idx).editor.selectRange(matchPos, matchPos + findQuery.length());
				scrollToEntry(idx);
				return;
			}
		}
		showToast(Component.translatable("command_block_inspector.ide.find.none").getString());
	}

	private void replaceInFocused() {
		if (findQuery.isEmpty() || entries.isEmpty()) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		String current = focused.editor.getValue();
		String replaced = current.replace(findQuery, replaceQuery);
		if (!replaced.equals(current)) {
			focused.editor.setValueWithUndo(replaced);
			focused.dirty = true;
			layoutEntries();
			showToast(Component.translatable("command_block_inspector.ide.find.replaced_one").getString());
		}
	}

	private void replaceAllMatches() {
		if (findQuery.isEmpty() || entries.isEmpty()) {
			return;
		}
		int blocksChanged = 0;
		int occurrences = 0;
		for (BlockEntry entry : entries) {
			String current = entry.editor.getValue();
			int count = countOccurrences(current, findQuery);
			if (count > 0) {
				entry.editor.setValueWithUndo(current.replace(findQuery, replaceQuery));
				entry.dirty = true;
				blocksChanged++;
				occurrences += count;
			}
		}
		layoutEntries();
		if (occurrences > 0) {
			showToast(Component.translatable("command_block_inspector.ide.find.replaced_all", occurrences, blocksChanged).getString());
		} else {
			showToast(Component.translatable("command_block_inspector.ide.find.none").getString());
		}
	}

	private static int countOccurrences(String haystack, String needle) {
		if (needle.isEmpty()) {
			return 0;
		}
		int count = 0;
		int idx = 0;
		while ((idx = haystack.indexOf(needle, idx)) >= 0) {
			count++;
			idx += needle.length();
		}
		return count;
	}

	private void moveFocused(int delta) {
		if (entries.size() < 2) {
			return;
		}
		int target = focusedIndex + delta;
		if (target < 0 || target >= entries.size()) {
			return;
		}
		BlockEntry a = entries.get(focusedIndex);
		BlockEntry b = entries.get(target);

		String tmpCmd = a.editor.getValue();
		boolean tmpCond = a.conditional;
		boolean tmpAuto = a.automatic;
		boolean tmpOut = a.trackOutput;

		a.editor.setValueWithUndo(b.editor.getValue());
		a.conditional = b.conditional;
		a.automatic = b.automatic;
		a.trackOutput = b.trackOutput;
		a.dirty = true;

		b.editor.setValueWithUndo(tmpCmd);
		b.conditional = tmpCond;
		b.automatic = tmpAuto;
		b.trackOutput = tmpOut;
		b.dirty = true;

		focusEntry(target);
		scrollToEntry(target);
	}

	private void copyBlockPayload(BlockEntry from, BlockEntry to) {
		to.editor.setValueWithUndo(from.editor.getValue());
		to.conditional = from.conditional;
		to.automatic = from.automatic;
		to.trackOutput = from.trackOutput;
		to.dirty = true;
	}

	private void insertAfterFocused() {
		if (entries.isEmpty()) {
			return;
		}
		// Reuse the first existing empty block ahead instead of placing a new chain block
		int emptyIdx = -1;
		for (int i = focusedIndex + 1; i < entries.size(); i++) {
			if (entries.get(i).editor.getValue().isBlank()) {
				emptyIdx = i;
				break;
			}
		}
		if (emptyIdx >= 0) {
			for (int i = emptyIdx; i > focusedIndex + 1; i--) {
				copyBlockPayload(entries.get(i - 1), entries.get(i));
			}
			BlockEntry slot = entries.get(focusedIndex + 1);
			slot.editor.setValueWithUndo("");
			slot.conditional = false;
			slot.automatic = true;
			slot.trackOutput = true;
			slot.dirty = true;
			focusEntry(focusedIndex + 1);
			scrollToEntry(focusedIndex + 1);
			showToast(Component.translatable("command_block_inspector.ide.toast.inserted").getString());
			return;
		}

		pendingInsertAfterIndex = focusedIndex;
		appendChainBlock();
	}

	private void deleteFocused() {
		if (entries.isEmpty()) {
			return;
		}
		for (int i = focusedIndex; i < entries.size() - 1; i++) {
			copyBlockPayload(entries.get(i + 1), entries.get(i));
		}
		BlockEntry tail = entries.get(entries.size() - 1);
		tail.editor.setValueWithUndo("");
		tail.dirty = true;
		layoutEntries();
		showToast(Component.translatable("command_block_inspector.ide.toast.deleted").getString());
	}

	private boolean canRunFocused() {
		return !entries.get(focusedIndex).automatic;
	}

	private void runFocusedOnce() {
		if (entries.isEmpty() || this.minecraft == null || this.minecraft.player == null) {
			return;
		}
		ClientPacketListener connection = this.minecraft.getConnection();
		if (connection == null) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		if (focused.automatic) {
			return;
		}
		// Save other dirty blocks in the chain (skip focused since the Run packet writes it directly)
		for (BlockEntry entry : entries) {
			if (entry != focused && entry.dirty) {
				String rawText = entry.editor.getValue();
				String collapsed = CommandLayoutStore.collapseCommand(rawText);
				CommandLayoutStore.saveLayout(entry.pos, rawText);
				if (CommandBlockWriter.write(
						this.minecraft,
						entry.pos,
						collapsed,
						entry.mode,
						entry.trackOutput,
						entry.conditional,
						entry.automatic,
						entry.originalMode,
						entry.originalConditional,
						entry.facing,
						entry.originalFacing)) {
					entry.originalMode = entry.mode;
					entry.originalConditional = entry.conditional;
					entry.originalFacing = entry.facing;
					entry.dirty = false;
				}
			}
		}
		CommandLayoutStore.saveLayout(focused.pos, focused.editor.getValue());
		focused.originalMode = focused.mode;
		focused.originalConditional = focused.conditional;
		focused.originalFacing = focused.facing;
		focused.dirty = false;

		String cmd = CommandLayoutStore.collapseCommand(focused.editor.getValue());
		if (this.minecraft.player.canUseGameMasterBlocks()) {
			// Suppress both synthetic "Command set:" echoes from the 2-tick auto=true -> auto=false pulse
			suppressRunEchoCount = 2;
			suppressRunEchoUntil = System.currentTimeMillis() + 1500L;
			connection.send(new ServerboundSetCommandBlockPacket(
					focused.pos, cmd, focused.mode, focused.trackOutput, focused.conditional, true));
		} else {
			connection.sendCommand(String.format(
					Locale.ROOT,
					"data merge block %d %d %d {auto:1b}",
					focused.pos.getX(), focused.pos.getY(), focused.pos.getZ()));
		}
		pendingRunResetEntry = focused;
		pendingRunResetTicks = 2;
		showToast(Component.translatable("command_block_inspector.ide.toast.ran").getString());
	}

	private void openFunctionForEntry(BlockEntry entry) {
		if (this.minecraft == null) {
			return;
		}
		String fnId = DatapackFunctionHelper.extractFunctionId(entry.editor.getValue());
		if (fnId == null) {
			return;
		}
		DatapackFunctionHelper.ResolvedFunction resolved = DatapackFunctionHelper.resolve(this.minecraft, fnId);
		if (resolved == null) {
			showToast(Component.translatable("command_block_inspector.ide.fn.not_found", fnId).getString());
			return;
		}
		this.minecraft.gui.setScreen(new McFunctionEditorScreen(this, resolved));
	}

	private void insertRgbIntoFocused(String value) {
		if (entries.isEmpty()) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		focused.editor.setFocused(true);
		focused.editor.insertAtCursor(value);
		focused.dirty = true;
		layoutEntries();
		showToast(Component.translatable("command_block_inspector.ide.rgb.inserted", value).getString());
	}

	private int indexColumnWidth() {
		return this.font.width("*#" + Math.max(9, entries.size())) + 4;
	}

	private int coordsColumnWidth(BlockEntry entry) {
		if (!Config.get().ideShowCoordinates) {
			return 0;
		}
		String sx = Integer.toString(entry.pos.getX());
		String sy = Integer.toString(entry.pos.getY());
		String sz = Integer.toString(entry.pos.getZ());
		return this.font.width(sx) + this.font.width(sy) + this.font.width(sz) + this.font.width(" ") * 2 + 6;
	}

	private void layoutEntries() {
		int contentY = listY - scrollOffset;
		int totalHeight = 0;
		int idxColW = indexColumnWidth();
		int leftControlsW = 2 + BLOCK_PAD_X + idxColW + ICON_SIZE + 4 + CHIP_SIZE + 3 + CHIP_SIZE + 5;

		for (BlockEntry entry : entries) {
			entry.editor.setAccentColor(CommandBlockTheme.accentColor(entry.mode));
			int rightCoordsW = coordsColumnWidth(entry);
			int fnW = DatapackFunctionHelper.extractFunctionId(entry.editor.getValue()) != null ? this.font.width("fn") + 10 : 0;
			int editorX = listX + leftControlsW;
			int editorW = Math.max(80, listWidth - leftControlsW - rightCoordsW - fnW - BLOCK_PAD_X);

			// Set bounds first with current width so preferredHeight knows whether horizontal scrollbar is needed
			entry.editor.setBounds(editorX, contentY + BLOCK_PAD_Y, editorW);
			int editorH = entry.editor.computePreferredHeight();
			int mainRowH = Math.max(ICON_SIZE, editorH);
			boolean showOutput = Config.get().ideShowLastOutput && entry.trackOutput && !entry.lastOutput.isEmpty();
			int cardH = BLOCK_PAD_Y + mainRowH + (showOutput ? 12 : 0) + BLOCK_PAD_Y;

			entry.cardX = listX;
			entry.cardY = contentY;
			entry.cardW = listWidth;
			entry.cardH = cardH;
			entry.editor.setBounds(editorX, contentY + BLOCK_PAD_Y + (mainRowH - editorH) / 2, editorW);

			contentY += cardH + CARD_GAP;
			totalHeight += cardH + CARD_GAP;
		}

		if (totalHeight > 0) {
			totalHeight -= CARD_GAP;
		}
		maxScroll = Math.max(0, totalHeight - listHeight);
		if (scrollOffset > maxScroll) {
			scrollOffset = maxScroll;
			layoutEntries();
		}
	}

	private void scrollToEntry(int index) {
		if (index < 0 || index >= entries.size()) {
			return;
		}
		layoutEntries();
		BlockEntry entry = entries.get(index);
		int top = entry.cardY;
		int bottom = entry.cardY + entry.cardH;
		if (top < listY) {
			scrollOffset = Math.max(0, scrollOffset - (listY - top));
			layoutEntries();
		} else if (bottom > listY + listHeight) {
			scrollOffset = Math.min(maxScroll, scrollOffset + (bottom - (listY + listHeight)));
			layoutEntries();
		}
	}

	private void openVanillaScreen() {
		if (entries.isEmpty() || this.minecraft == null || this.minecraft.level == null) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		if (this.minecraft.level.getBlockEntity(focused.pos) instanceof CommandBlockEntity entity) {
			CommandBlockEditScreen vanillaScreen = new CommandBlockEditScreen(entity);
			this.minecraft.gui.setScreen(vanillaScreen);
			// Populate fields and enable all buttons immediately (vanilla normally waits for a packet)
			vanillaScreen.updateGui();
		}
	}

	private void formatFocused() {
		if (entries.isEmpty()) {
			return;
		}
		BlockEntry focused = entries.get(focusedIndex);
		String current = focused.editor.getValue();
		String formatted = CommandLayoutStore.toggleFormat(current);
		if (!formatted.equals(current)) {
			focused.editor.setValueWithUndo(formatted);
			focused.dirty = true;
			layoutEntries();
		}
	}

	private void appendChainBlock() {
		if (entries.isEmpty() || this.minecraft == null || this.minecraft.level == null) {
			return;
		}
		ClientPacketListener connection = this.minecraft.getConnection();
		if (connection == null) {
			return;
		}

		BlockEntry tail = entries.get(entries.size() - 1);
		Direction facing = tail.facing != null
				? tail.facing
				: ChainDiscoverer.facingOf(this.minecraft.level.getBlockState(tail.pos));
		if (facing == null) {
			return;
		}

		// If the tail block was rotated in the IDE, apply its rotation first so the chain stays connected
		if (tail.facing != null && tail.facing != tail.originalFacing) {
			String rawText = tail.editor.getValue();
			String collapsed = CommandLayoutStore.collapseCommand(rawText);
			CommandLayoutStore.saveLayout(tail.pos, rawText);
			if (CommandBlockWriter.write(
					this.minecraft,
					tail.pos,
					collapsed,
					tail.mode,
					tail.trackOutput,
					tail.conditional,
					tail.automatic,
					tail.originalMode,
					tail.originalConditional,
					tail.facing,
					tail.originalFacing)) {
				tail.originalMode = tail.mode;
				tail.originalConditional = tail.conditional;
				tail.originalFacing = tail.facing;
				tail.dirty = false;
			}
		}

		BlockPos target = tail.pos.relative(facing);
		if (!this.minecraft.level.getBlockState(target).canBeReplaced()) {
			showToast(Component.translatable("command_block_inspector.chain.no_room").getString());
			return;
		}

		connection.sendCommand(String.format(
				Locale.ROOT,
				"setblock %d %d %d minecraft:chain_command_block[facing=%s,conditional=false]{auto:1b}",
				target.getX(), target.getY(), target.getZ(), facing.getSerializedName()));

		pendingAppendPos = target.immutable();
		pendingAppendTicks = 40;
	}

	private void applyAll() {
		int saved = 0;
		for (BlockEntry entry : entries) {
			if (entry.dirty) {
				String rawText = entry.editor.getValue();
				String collapsed = CommandLayoutStore.collapseCommand(rawText);
				CommandLayoutStore.saveLayout(entry.pos, rawText);
				boolean sent = CommandBlockWriter.write(
						this.minecraft,
						entry.pos,
						collapsed,
						entry.mode,
						entry.trackOutput,
						entry.conditional,
						entry.automatic,
						entry.originalMode,
						entry.originalConditional,
						entry.facing,
						entry.originalFacing);
				if (sent) {
					entry.originalMode = entry.mode;
					entry.originalConditional = entry.conditional;
					entry.originalFacing = entry.facing;
					entry.dirty = false;
					saved++;
				}
			} else {
				CommandLayoutStore.saveLayout(entry.pos, entry.editor.getValue());
			}
		}

		if (saved > 0) {
			showToast(Component.translatable("command_block_inspector.ide.toast.applied", saved).getString());
		} else {
			showToast(Component.translatable("command_block_inspector.ide.toast.no_changes").getString());
		}
	}

	private void applyAllAndClose() {
		applyAll();
		onClose();
	}

	private void showToast(String message) {
		statusToast = message;
		statusToastUntil = System.currentTimeMillis() + 2600L;
	}

	private void playClick(float pitch) {
		if (this.minecraft != null) {
			this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.25F));
		}
	}

	private int focusedAccent() {
		if (entries.isEmpty()) {
			return CommandBlockTheme.COLOR_IMPULSE;
		}
		return CommandBlockTheme.accentColor(entries.get(focusedIndex).mode);
	}

	private int dirtyCount() {
		int count = 0;
		for (BlockEntry entry : entries) {
			if (entry.dirty) {
				count++;
			}
		}
		return count;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
		extractBackground(extractor, mouseX, mouseY, partialTick);

		float opacity = Math.clamp(Config.get().ideOpacity, Config.MIN_OPACITY, Config.MAX_OPACITY);
		int panelBgAlpha = Math.round(255.0F * opacity);
		int cardBgAlpha = Math.round(255.0F * Math.clamp(opacity * 0.85F, 0.03F, 1.0F));

		// Main card surface matching CardScreen with true configurable opacity
		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, (panelBgAlpha << 24) | 0x101014);
		extractor.fill(panelX, panelY, panelX + panelWidth, panelY + 2, focusedAccent());
		extractor.fill(panelX, panelY + panelHeight - 1, panelX + panelWidth, panelY + panelHeight, CommandBlockTheme.COLOR_BORDER);

		// Header title & subtitle
		extractor.text(this.font, getTitle(), panelX + PADDING, panelY + 9, CommandBlockTheme.COLOR_TITLE);
		String subtitle = buildSubtitle();
		int subtitleColor = (statusToast != null && System.currentTimeMillis() < statusToastUntil)
				? CommandBlockTheme.COLOR_ON
				: CommandBlockTheme.COLOR_MUTED;
		extractor.text(this.font, subtitle, panelX + PADDING, panelY + 21, subtitleColor);

		// Header divider
		extractor.fill(panelX + PADDING, panelY + HEADER_HEIGHT - 2, panelX + panelWidth - PADDING, panelY + HEADER_HEIGHT - 1,
				CommandBlockTheme.COLOR_BORDER);

		for (ButtonRect btn : headerButtons) {
			renderButton(extractor, btn, mouseX, mouseY);
		}

		// Optional Find & Replace bar below header
		if (findBarOpen) {
			renderFindBar(extractor, mouseX, mouseY);
		}

		String hoverTooltip = null;

		// Scrollable list of compact command block rows
		extractor.enableScissor(listX - 1, listY, listX + listWidth + 1, listY + listHeight);
		for (int i = 0; i < entries.size(); i++) {
			BlockEntry entry = entries.get(i);
			if (entry.cardY + entry.cardH < listY || entry.cardY > listY + listHeight) {
				continue;
			}
			String tip = renderBlockRow(extractor, entry, i, cardBgAlpha, mouseX, mouseY);
			if (tip != null && mouseY >= listY && mouseY < listY + listHeight) {
				hoverTooltip = tip;
			}
		}
		extractor.disableScissor();

		// Vertical scrollbar (clickable & draggable)
		if (maxScroll > 0) {
			int trackX = listX + listWidth + 4;
			int thumbH = Math.max(20, (int) ((float) listHeight * listHeight / (listHeight + maxScroll)));
			int thumbY = listY + (int) ((float) scrollOffset / maxScroll * (listHeight - thumbH));
			boolean barHover = draggingVScroll
					|| (mouseX >= trackX - 2 && mouseX <= trackX + SCROLLBAR_WIDTH + 2 && mouseY >= listY && mouseY < listY + listHeight);
			extractor.fill(trackX, listY, trackX + SCROLLBAR_WIDTH, listY + listHeight, barHover ? 0x40FFFFFF : 0x26FFFFFF);
			extractor.fill(trackX, thumbY, trackX + SCROLLBAR_WIDTH, thumbY + thumbH, barHover ? 0xFFFFFFFF : focusedAccent());
		}

		// Footer divider & buttons
		int footerY = panelY + panelHeight - FOOTER_HEIGHT;
		extractor.fill(panelX + PADDING, footerY, panelX + panelWidth - PADDING, footerY + 1, CommandBlockTheme.COLOR_BORDER_SUBTLE);

		for (ButtonRect btn : footerButtons) {
			renderButton(extractor, btn, mouseX, mouseY);
		}

		// Hover tooltip for compact icon/toggle chips
		boolean rgbOpen = rgbPicker != null && rgbPicker.isOpen();
		boolean exportOpen = exportPopup != null && exportPopup.isOpen();
		boolean snippetOpen = snippetPopup != null && snippetPopup.isOpen();
		if (hoverTooltip != null && !rgbOpen && !exportOpen && !snippetOpen && (entries.isEmpty() || !entries.get(focusedIndex).editor.isSuggestionsOpen())) {
			renderTooltipPill(extractor, hoverTooltip, mouseX, mouseY);
		}

		// Autocomplete popup / usage hint
		if (!entries.isEmpty() && !rgbOpen && !exportOpen && !snippetOpen) {
			entries.get(focusedIndex).editor.renderSuggestionsOverlay(extractor, this.width, this.height, mouseX, mouseY);
		}

		// Floating popups rendered on top
		if (rgbOpen) {
			rgbPicker.render(extractor, mouseX, mouseY);
		}
		if (exportOpen) {
			exportPopup.render(extractor, mouseX, mouseY);
		}
		if (snippetOpen) {
			snippetPopup.render(extractor, mouseX, mouseY);
		}
	}

	private void renderTooltipPill(GuiGraphicsExtractor extractor, String text, int mouseX, int mouseY) {
		extractor.nextStratum();
		int w = this.font.width(text) + 12;
		int h = 15;
		int x = Math.max(6, Math.min(mouseX + 8, this.width - w - 6));
		int y = mouseY - h - 6;
		if (y < 6) {
			y = mouseY + 12;
		}
		extractor.fill(x, y, x + w, y + h, 0xEE101014);
		extractor.fill(x, y, x + 2, y + h, focusedAccent());
		extractor.fill(x, y, x + w, y + 1, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x, y + h - 1, x + w, y + h, CommandBlockTheme.COLOR_BORDER);
		extractor.fill(x + w - 1, y, x + w, y + h, CommandBlockTheme.COLOR_BORDER);
		extractor.text(this.font, text, x + 6, y + 4, CommandBlockTheme.COLOR_LABEL);
	}

	private String buildSubtitle() {
		if (statusToast != null && System.currentTimeMillis() < statusToastUntil) {
			return statusToast;
		}
		int total = entries.size();
		int dirty = dirtyCount();
		if (dirty > 0) {
			return Component.translatable("command_block_inspector.ide.subtitle.dirty", total, dirty).getString();
		}
		return Component.translatable("command_block_inspector.ide.subtitle.clean", total).getString();
	}

	private String renderBlockRow(GuiGraphicsExtractor extractor, BlockEntry entry, int index, int cardBgAlpha, int mouseX, int mouseY) {
		int x = entry.cardX;
		int y = entry.cardY;
		int w = entry.cardW;
		int h = entry.cardH;
		boolean isFocused = index == focusedIndex;
		int accent = CommandBlockTheme.accentColor(entry.mode);
		String tooltip = null;

		// Row body & 2 px variant accent stripe
		extractor.fill(x, y, x + w, y + h, (cardBgAlpha << 24) | 0x14141A);
		if (isFocused) {
			extractor.fill(x + 2, y, x + w, y + h, 0x14FFFFFF);
		}
		extractor.fill(x, y, x + 2, y + h, accent);

		int outline = isFocused ? accent : CommandBlockTheme.COLOR_BORDER_SUBTLE;
		extractor.fill(x + 2, y, x + w, y + 1, outline);
		extractor.fill(x + 2, y + h - 1, x + w, y + h, outline);
		extractor.fill(x + w - 1, y, x + w, y + h, outline);

		int centerY = y + BLOCK_PAD_Y + Math.max(ICON_SIZE, entry.editor.getHeight()) / 2;
		int cursorX = x + 2 + BLOCK_PAD_X;
		int idxColW = indexColumnWidth();

		// Compact index (#1, *#1 if unsaved, !#1 in red if syntax error)
		boolean hasErr = entry.editor.hasSyntaxError();
		boolean hasFindMatch = findBarOpen && !findQuery.isEmpty()
				&& entry.editor.getValue().toLowerCase(Locale.ROOT).contains(findQuery.toLowerCase(Locale.ROOT));
		String idxLabel = (hasErr ? "!" : (entry.dirty ? "*" : "")) + "#" + (index + 1);
		int idxColor = hasErr
				? CommandBlockTheme.COLOR_WARNING
				: (hasFindMatch || entry.dirty ? CommandBlockTheme.COLOR_GOLD : CommandBlockTheme.COLOR_MUTED);
		int idxY = centerY - this.font.lineHeight / 2 + 1;
		extractor.text(this.font, idxLabel, cursorX, idxY, idxColor);
		if (hasErr && mouseX >= cursorX && mouseX < cursorX + idxColW && mouseY >= y && mouseY < y + h) {
			tooltip = entry.editor.getSyntaxError();
		}
		cursorX += idxColW;

		// Clickable 16x16 Command Block icon
		int iconY = centerY - ICON_SIZE / 2;
		entry.iconRect = new Rect(cursorX, iconY, ICON_SIZE, ICON_SIZE);
		extractor.nextStratum();
		CommandBlockTheme.drawBlockIcon(extractor, entry.mode, entry.conditional, cursorX, iconY, ICON_SIZE, 1.0F, true);
		if (entry.mode == CommandBlockEntity.Mode.AUTO && (entry.automatic || entry.powered)) {
			CommandBlockTheme.drawRunningBadge(extractor, cursorX, iconY, ICON_SIZE, 7, 1.0F,
					System.currentTimeMillis(), Config.get().animations);
		}
		if (entry.iconRect.contains(mouseX, mouseY)) {
			String cond = Component.translatable(entry.conditional
					? "advMode.mode.conditional"
					: "advMode.mode.unconditional").getString();
			tooltip = CommandBlockTheme.modeDisplayName(entry.mode) + " (" + cond + ") - Click: Type | Shift+Click: Conditional | Right-Click: Redstone";
		}
		cursorX += ICON_SIZE + 4;

		// Compact A / R chip (Always Active = green, Needs Redstone = red)
		int chipY = centerY - CHIP_SIZE / 2;
		String autoText = entry.automatic ? "A" : "R";
		int autoColor = entry.automatic ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF;
		entry.autoChip = drawFixedChip(extractor, cursorX, chipY, CHIP_SIZE, CHIP_SIZE, autoText, autoColor, mouseX, mouseY);
		if (entry.autoChip.contains(mouseX, mouseY)) {
			tooltip = Component.translatable(entry.automatic
					? "advMode.mode.autoexec.bat"
					: "advMode.mode.redstoneTriggered").getString();
		}
		cursorX += CHIP_SIZE + 3;

		// Compact O / X chip (Track Output)
		String outText = entry.trackOutput ? "O" : "X";
		int outColor = entry.trackOutput ? CommandBlockTheme.COLOR_ON : CommandBlockTheme.COLOR_OFF;
		entry.outputChip = drawFixedChip(extractor, cursorX, chipY, CHIP_SIZE, CHIP_SIZE, outText, outColor, mouseX, mouseY);
		if (entry.outputChip.contains(mouseX, mouseY)) {
			tooltip = Component.translatable("command_block_inspector.track_output",
					Component.translatable(entry.trackOutput ? "command_block_inspector.true" : "command_block_inspector.false").getString()).getString();
		}

		// Inline command editor
		entry.editor.render(extractor);

		// Optional inline 'fn' jump chip when this block calls a datapack function
		int rightCursor = x + w - BLOCK_PAD_X;
		if (Config.get().ideShowCoordinates) {
			String sx = Integer.toString(entry.pos.getX());
			String sy = Integer.toString(entry.pos.getY());
			String sz = Integer.toString(entry.pos.getZ());
			int spaceW = this.font.width(" ");
			int coordsW = this.font.width(sx) + this.font.width(sy) + this.font.width(sz) + spaceW * 2;
			int cx = rightCursor - coordsW;
			int cy = centerY - this.font.lineHeight / 2 + 1;
			extractor.text(this.font, sx, cx, cy, CommandBlockTheme.COLOR_AXIS_X);
			cx += this.font.width(sx) + spaceW;
			extractor.text(this.font, sy, cx, cy, CommandBlockTheme.COLOR_AXIS_Y);
			cx += this.font.width(sy) + spaceW;
			extractor.text(this.font, sz, cx, cy, CommandBlockTheme.COLOR_AXIS_Z);
			rightCursor -= coordsW + 6;
		}

		String fnId = DatapackFunctionHelper.extractFunctionId(entry.editor.getValue());
		if (fnId != null) {
			int fnW = this.font.width("fn") + 8;
			entry.fnChip = drawFixedChip(extractor, rightCursor - fnW, chipY, fnW, CHIP_SIZE,
					"fn", CommandBlockTheme.COLOR_SYNTAX_RESOURCE, mouseX, mouseY);
			if (entry.fnChip.contains(mouseX, mouseY)) {
				tooltip = Component.translatable("command_block_inspector.ide.fn.tooltip", fnId).getString();
			}
		} else {
			entry.fnChip = null;
		}

		// Optional last output line underneath
		if (Config.get().ideShowLastOutput && entry.trackOutput && !entry.lastOutput.isEmpty()) {
			int outY = y + BLOCK_PAD_Y + Math.max(ICON_SIZE, entry.editor.getHeight()) + 2;
			String prefix = Component.translatable("command_block_inspector.last_output", entry.lastOutput).getString();
			String fitted = this.font.plainSubstrByWidth(prefix, entry.editor.getWidth());
			extractor.text(this.font, fitted, entry.editor.getX(), outY, CommandBlockTheme.COLOR_MUTED);
		}

		return tooltip;
	}

	private Rect drawFixedChip(GuiGraphicsExtractor extractor, int x, int y, int w, int h, String text, int textColor, int mouseX, int mouseY) {
		boolean hovered = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		extractor.fill(x, y, x + w, y + h, hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		int tx = x + (w - this.font.width(text)) / 2;
		int ty = y + (h - this.font.lineHeight) / 2 + 1;
		extractor.text(this.font, text, tx, ty, textColor);
		return new Rect(x, y, w, h);
	}

	private void renderFindBar(GuiGraphicsExtractor extractor, int mouseX, int mouseY) {
		int barY = panelY + HEADER_HEIGHT + 1;
		extractor.fill(panelX + PADDING, barY, panelX + panelWidth - PADDING, barY + FIND_BAR_HEIGHT - 2, 0xCC14141C);
		if (findInputRect != null) {
			renderMiniField(extractor, findInputRect, findQuery,
					Component.translatable("command_block_inspector.ide.find.placeholder").getString(),
					findFocusField == 0, CommandBlockTheme.COLOR_GOLD);
		}
		if (replaceInputRect != null) {
			renderMiniField(extractor, replaceInputRect, replaceQuery,
					Component.translatable("command_block_inspector.ide.find.replace_placeholder").getString(),
					findFocusField == 1, CommandBlockTheme.COLOR_CHAIN);
		}
		for (ButtonRect btn : findBarButtons) {
			renderButton(extractor, btn, mouseX, mouseY);
		}
	}

	private void renderMiniField(GuiGraphicsExtractor extractor, Rect rect, String value, String placeholder, boolean focused, int accent) {
		extractor.fill(rect.x, rect.y, rect.x + rect.w, rect.y + rect.h, 0xE60A0A0E);
		int border = focused ? accent : CommandBlockTheme.COLOR_BORDER_SUBTLE;
		extractor.fill(rect.x, rect.y, rect.x + rect.w, rect.y + 1, border);
		extractor.fill(rect.x, rect.y + rect.h - 1, rect.x + rect.w, rect.y + rect.h, border);
		extractor.fill(rect.x, rect.y, rect.x + 1, rect.y + rect.h, border);
		extractor.fill(rect.x + rect.w - 1, rect.y, rect.x + rect.w, rect.y + rect.h, border);

		int textY = rect.y + (rect.h - this.font.lineHeight) / 2 + 1;
		String shown = value.isEmpty() ? placeholder : value;
		int color = value.isEmpty() ? CommandBlockTheme.COLOR_MUTED : CommandBlockTheme.COLOR_TITLE;
		String fitted = this.font.plainSubstrByWidth(shown, rect.w - 8);
		extractor.text(this.font, fitted, rect.x + 4, textY, color);

		if (focused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
			int cx = rect.x + 4 + (value.isEmpty() ? 0 : this.font.width(fitted));
			extractor.fill(cx, rect.y + 3, cx + 1, rect.y + rect.h - 3, 0xFFFFFFFF);
		}
	}

	private void renderButton(GuiGraphicsExtractor extractor, ButtonRect btn, int mouseX, int mouseY) {
		boolean hovered = btn.contains(mouseX, mouseY);
		extractor.fill(btn.x, btn.y, btn.x + btn.w, btn.y + btn.h,
				hovered ? CommandBlockTheme.COLOR_ROW_HOVER : CommandBlockTheme.COLOR_ROW_BG);
		extractor.fill(btn.x, btn.y, btn.x + 2, btn.y + btn.h, btn.accent);
		if (btn.label.equals("\u0001UP") || btn.label.equals("\u0001DOWN")) {
			// Pixel-perfect mirrored 5x3 up/down triangles
			int cx = btn.x + 2 + (btn.w - 2) / 2;
			int cy = btn.y + btn.h / 2;
			int col = CommandBlockTheme.COLOR_LABEL;
			if (btn.label.equals("\u0001UP")) {
				extractor.fill(cx, cy - 2, cx + 1, cy - 1, col);
				extractor.fill(cx - 1, cy - 1, cx + 2, cy, col);
				extractor.fill(cx - 2, cy, cx + 3, cy + 1, col);
			} else {
				extractor.fill(cx - 2, cy - 1, cx + 3, cy, col);
				extractor.fill(cx - 1, cy, cx + 2, cy + 1, col);
				extractor.fill(cx, cy + 1, cx + 1, cy + 2, col);
			}
			return;
		}
		int textY = btn.y + (btn.h - this.font.lineHeight) / 2 + 1;
		extractor.text(this.font, btn.label, btn.x + 7, textY, CommandBlockTheme.COLOR_LABEL);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x();
		double my = event.y();

		// 0. Floating Export, Snippets & RGB popups get top priority when open
		if (snippetPopup != null && snippetPopup.isOpen()) {
			if (snippetPopup.mouseClicked(event)) {
				return true;
			}
		}

		if (exportPopup != null && exportPopup.isOpen()) {
			if (exportPopup.contains(mx, my)) {
				exportPopup.mouseClicked(event);
				return true;
			}
			exportPopup.close();
			if (!entries.isEmpty()) {
				entries.get(focusedIndex).editor.setFocused(true);
			}
		}

		if (rgbPicker != null && rgbPicker.isOpen()) {
			if (rgbPicker.contains(mx, my)) {
				rgbPicker.mouseClicked(event);
				layoutChromeButtons();
				return true;
			}
			// Clicking the RGB button itself toggles it closed cleanly; clicking elsewhere closes it
			rgbPicker.close();
			for (ButtonRect btn : footerButtons) {
				if (btn.x == rgbButtonX && btn.contains(mx, my)) {
					playClick(1.0F);
					return true;
				}
			}
		}

		// 1. Suggestion overlay of the focused editor gets top priority
		if (!entries.isEmpty() && entries.get(focusedIndex).editor.isMouseOverSuggestions(mx, my)) {
			if (entries.get(focusedIndex).editor.mouseClicked(event, doubleClick)) {
				layoutEntries();
				return true;
			}
		}

		// 2. Find & Replace bar clicks
		if (findBarOpen && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (findInputRect != null && findInputRect.contains(mx, my)) {
				findFocusField = 0;
				unfocusAllEditors();
				return true;
			}
			if (replaceInputRect != null && replaceInputRect.contains(mx, my)) {
				findFocusField = 1;
				unfocusAllEditors();
				return true;
			}
			for (ButtonRect btn : findBarButtons) {
				if (btn.contains(mx, my)) {
					playClick(1.0F);
					btn.action.run();
					return true;
				}
			}
		}

		// 2b. Vertical scrollbar click & drag
		if (maxScroll > 0 && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			int trackX = listX + listWidth + 4;
			if (mx >= trackX - 3 && mx <= trackX + SCROLLBAR_WIDTH + 3 && my >= listY && my < listY + listHeight) {
				int thumbH = Math.max(20, (int) ((float) listHeight * listHeight / (listHeight + maxScroll)));
				int thumbY = listY + (int) ((float) scrollOffset / maxScroll * (listHeight - thumbH));
				if (my < thumbY || my > thumbY + thumbH) {
					double ratio = Math.clamp((my - listY - thumbH / 2.0) / Math.max(1.0, listHeight - thumbH), 0.0, 1.0);
					scrollOffset = (int) Math.round(ratio * maxScroll);
					layoutEntries();
				}
				draggingVScroll = true;
				vScrollDragStartMouseY = my;
				vScrollDragStartOffset = scrollOffset;
				return true;
			}
		}

		// 3. Header & footer buttons
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			for (ButtonRect btn : headerButtons) {
				if (btn.contains(mx, my)) {
					playClick(1.0F);
					btn.action.run();
					return true;
				}
			}
			for (ButtonRect btn : footerButtons) {
				if (btn.contains(mx, my)) {
					playClick(1.0F);
					btn.action.run();
					return true;
				}
			}
		}

		// 3. Block rows inside the scroll viewport
		if (mx >= listX && mx < listX + listWidth && my >= listY && my < listY + listHeight) {
			for (int i = 0; i < entries.size(); i++) {
				BlockEntry entry = entries.get(i);
				if (my < entry.cardY || my >= entry.cardY + entry.cardH) {
					continue;
				}

				focusEntry(i);

				// Icon supports Left-Click (cycle mode), Shift+Left-Click (conditional), Right-Click (always active)
				if (entry.iconRect != null && entry.iconRect.contains(mx, my)) {
					if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
						entry.automatic = !entry.automatic;
					} else if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
						if (event.hasShiftDown()) {
							entry.conditional = !entry.conditional;
						} else {
							entry.cycleMode();
						}
					} else {
						return true;
					}
					entry.dirty = true;
					playClick(1.1F);
					layoutEntries();
					layoutChromeButtons();
					return true;
				}

				if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
					if (entry.autoChip != null && entry.autoChip.contains(mx, my)) {
						entry.automatic = !entry.automatic;
						entry.dirty = true;
						playClick(1.1F);
						layoutChromeButtons();
						return true;
					}
					if (entry.outputChip != null && entry.outputChip.contains(mx, my)) {
						entry.trackOutput = !entry.trackOutput;
						entry.dirty = true;
						playClick(1.1F);
						layoutEntries();
						return true;
					}
					if (entry.fnChip != null && entry.fnChip.contains(mx, my)) {
						playClick(1.1F);
						openFunctionForEntry(entry);
						return true;
					}
				}

				if (entry.editor.mouseClicked(event, doubleClick)) {
					return true;
				}
				return true;
			}
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (draggingVScroll && maxScroll > 0) {
			int thumbH = Math.max(20, (int) ((float) listHeight * listHeight / (listHeight + maxScroll)));
			double dy = event.y() - vScrollDragStartMouseY;
			int delta = (int) Math.round(dy / Math.max(1.0, listHeight - thumbH) * maxScroll);
			scrollOffset = Math.clamp(vScrollDragStartOffset + delta, 0, maxScroll);
			layoutEntries();
			return true;
		}
		if (rgbPicker != null && rgbPicker.mouseDragged(event)) {
			layoutChromeButtons();
			return true;
		}
		if (!entries.isEmpty() && entries.get(focusedIndex).editor.mouseDragged(event)) {
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		draggingVScroll = false;
		if (rgbPicker != null) {
			rgbPicker.mouseReleased();
		}
		for (BlockEntry entry : entries) {
			entry.editor.mouseReleased();
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (snippetPopup != null && snippetPopup.mouseScrolled(mouseX, mouseY, scrollY)) {
			return true;
		}
		if (rgbPicker != null && rgbPicker.mouseScrolled(mouseX, mouseY, scrollY)) {
			layoutChromeButtons();
			return true;
		}
		if (!entries.isEmpty()) {
			CodeEditWidget focusedEditor = entries.get(focusedIndex).editor;
			if (focusedEditor.mouseScrolledSuggestions(mouseX, mouseY, scrollY)) {
				return true;
			}
			boolean shiftDown = InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_LSHIFT)
					|| InputConstants.isKeyDown(this.minecraft.getWindow(), InputConstants.KEY_RSHIFT);
			if (focusedEditor.mouseScrolledHorizontal(mouseX, mouseY, scrollX, scrollY, shiftDown)) {
				return true;
			}
		}

		if (maxScroll > 0) {
			scrollOffset = Math.clamp(scrollOffset - (int) Math.round(scrollY * 24.0), 0, maxScroll);
			layoutEntries();
			return true;
		}

		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean ctrl = event.hasControlDownWithQuirk();
		int key = event.key();

		if (snippetPopup != null && snippetPopup.isOpen()) {
			return snippetPopup.keyPressed(event);
		}

		if (exportPopup != null && exportPopup.isOpen()) {
			boolean handled = exportPopup.keyPressed(event);
			if (!exportPopup.isOpen() && !entries.isEmpty()) {
				entries.get(focusedIndex).editor.setFocused(true);
			}
			return handled;
		}

		if (ctrl && (key == InputConstants.KEY_F || key == InputConstants.KEY_H)) {
			if (!findBarOpen) {
				toggleFindBar();
			}
			findFocusField = key == InputConstants.KEY_H ? 1 : 0;
			unfocusAllEditors();
			return true;
		}

		if (findBarOpen && findFocusField >= 0) {
			if (key == InputConstants.KEY_ESCAPE) {
				toggleFindBar();
				return true;
			}
			if (key == InputConstants.KEY_TAB) {
				findFocusField = 1 - findFocusField;
				return true;
			}
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				if (findFocusField == 0) {
					jumpToMatch(event.hasShiftDown() ? -1 : 1);
				} else {
					replaceInFocused();
				}
				return true;
			}
			if (key == InputConstants.KEY_BACKSPACE) {
				if (findFocusField == 0 && !findQuery.isEmpty()) {
					findQuery = findQuery.substring(0, findQuery.length() - 1);
				} else if (findFocusField == 1 && !replaceQuery.isEmpty()) {
					replaceQuery = replaceQuery.substring(0, replaceQuery.length() - 1);
				}
				return true;
			}
			if (event.isPaste()) {
				String clip = this.minecraft == null ? null : this.minecraft.keyboardHandler.getClipboard();
				if (clip != null && !clip.isEmpty()) {
					String clean = clip.replace('\n', ' ').replace('\r', ' ');
					if (findFocusField == 0) {
						findQuery += clean;
					} else {
						replaceQuery += clean;
					}
				}
				return true;
			}
		}

		if (ctrl && key == InputConstants.KEY_S) {
			playClick(1.15F);
			applyAll();
			return true;
		}

		if (ctrl && (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER)) {
			playClick(1.15F);
			applyAllAndClose();
			return true;
		}

		if (key == InputConstants.KEY_ESCAPE && rgbPicker != null && rgbPicker.isOpen()) {
			rgbPicker.close();
			return true;
		}

		if (event.hasAltDown() && key == InputConstants.KEY_UP) {
			focusPrevious();
			return true;
		}
		if (event.hasAltDown() && key == InputConstants.KEY_DOWN) {
			focusNext();
			return true;
		}

		if (!entries.isEmpty() && entries.get(focusedIndex).editor.keyPressed(event)) {
			layoutEntries();
			return true;
		}

		if (key == InputConstants.KEY_ESCAPE) {
			onClose();
			return true;
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (exportPopup != null && exportPopup.isOpen()) {
			return exportPopup.charTyped(event);
		}
		if (findBarOpen && findFocusField >= 0 && event.isAllowedChatCharacter()) {
			if (findFocusField == 0) {
				findQuery += event.codepointAsString();
			} else {
				replaceQuery += event.codepointAsString();
			}
			return true;
		}
		if (!entries.isEmpty() && entries.get(focusedIndex).editor.charTyped(event)) {
			layoutEntries();
			return true;
		}
		return super.charTyped(event);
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

	private record ButtonRect(int x, int y, int w, int h, String label, int accent, Runnable action) {
		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	private final class BlockEntry {
		final BlockPos pos;
		final CodeEditWidget editor;

		CommandBlockEntity.Mode mode = CommandBlockEntity.Mode.REDSTONE;
		CommandBlockEntity.Mode originalMode = CommandBlockEntity.Mode.REDSTONE;
		boolean conditional;
		boolean originalConditional;
		boolean automatic;
		boolean trackOutput = true;
		boolean powered;
		Direction facing;
		Direction originalFacing;
		String lastOutput = "";
		boolean dirty;

		int cardX;
		int cardY;
		int cardW;
		int cardH;
		Rect iconRect;
		Rect autoChip;
		Rect outputChip;
		Rect fnChip;

		BlockEntry(BlockPos pos, net.minecraft.client.gui.Font font) {
			this.pos = pos;
			this.editor = new CodeEditWidget(font, newText -> {
				this.dirty = true;
				layoutEntries();
			});
		}

		void loadFromEntity(CommandBlockEntity entity, ClientLevel level, boolean initial) {
			BaseCommandBlock logic = entity.getCommandBlock();
			this.mode = entity.getMode();
			this.originalMode = this.mode;
			this.conditional = entity.isConditional();
			this.originalConditional = this.conditional;
			this.automatic = entity.isAutomatic();
			this.trackOutput = logic.isTrackOutput();
			this.powered = entity.isPowered() || (level != null && level.hasNeighborSignal(pos));
			this.facing = level != null ? ChainDiscoverer.facingOf(level.getBlockState(pos)) : null;
			this.originalFacing = this.facing;

			Component out = logic.getLastOutput();
			this.lastOutput = out == null ? "" : out.getString().trim();

			String live = logic.getCommand();
			String restored = CommandLayoutStore.loadLayout(pos, live);
			this.editor.setAccentColor(CommandBlockTheme.accentColor(this.mode));
			this.editor.setValueSilently(restored);
			if (initial) {
				this.dirty = false;
			}
		}

		void cycleMode() {
			this.mode = switch (this.mode) {
				case REDSTONE -> CommandBlockEntity.Mode.SEQUENCE;
				case SEQUENCE -> CommandBlockEntity.Mode.AUTO;
				case AUTO -> CommandBlockEntity.Mode.REDSTONE;
			};
			this.editor.setAccentColor(CommandBlockTheme.accentColor(this.mode));
		}
	}
}
