package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.awt.Cursor;
import javax.swing.BoxLayout;
import java.awt.Component;
import java.awt.Font;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.JTabbedPane;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.JProgressBar;
import javax.swing.Box;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.ui.PluginPanel;

/** Read-only, server-authoritative Bingo snapshot. All Swing mutations occur on the EDT. */
public class SoloArmyBingoPanel extends PluginPanel
{
    private static final int MAX_DIMENSION = 40;
    private static final int VIEW_COLS = 5;
    private static final int TILE_DETAILS_HEIGHT = 265;
    private static final int BOARD_WIDTH = 215;
    private static final int RULES_TAB_INDEX = 4;
    private static final String SKILLING_BOARD = "Skilling";
    private static final String RULES_UNAVAILABLE = "Bingo rules are unavailable. Refresh from website to sync.";
    private final ItemManager itemManager;
    private final Consumer<String> bountyNotifier;
    private final Set<Integer> announcedBounties = new HashSet<>();
    private final Set<Integer> previousActiveBounties = new HashSet<>();
    private boolean bountyBaselineReady;
    private boolean disposed;
    private Timer iconRefreshTimer;
    private boolean refreshingSections;
    private final JLabel heading = new JLabel("Solo Army Bingo");
    private final JLabel status = new JLabel("Waiting for Bingo state...");
    private final JLabel personalPoints = new JLabel("", JLabel.RIGHT);
    private final JLabel eventTimer = new JLabel("");
    private final JComboBox<SectionChoice> sections = new JComboBox<>();
    private final JPanel boardGrid = new JPanel();
    private final JPanel details = new JPanel();
    private final JPanel eligibleItems = new JPanel();
    private final JLabel tileSummary = new JLabel("Select a tile");
    private final JPanel pager = new JPanel(new FlowLayout(FlowLayout.CENTER, 3, 0));
    private final JPanel dropsList = new SidebarList();
    private final Map<Integer, JsonObject> tileById = new HashMap<>();
    private final Map<Integer, String> itemNames = new HashMap<>();
    private final JButton previous = new JButton("◀");
    private final JButton next = new JButton("▶");
    private final JLabel page = new JLabel("");
    private final JPanel standingsList = new SidebarList();
    private final JTabbedPane tabs = new JTabbedPane();
    private final JButton[] navigationButtons = new JButton[5];
    private final SkillingPanel skillingPanel;
    private final JScrollPane skillingScroll;
    private final CardLayout boardViewLayout = new CardLayout();
    private final JPanel boardView = new JPanel(boardViewLayout);
    private JsonArray skillChallenges = new JsonArray();
    private boolean skillingAvailable;
    private boolean skillingSelected;
    private final JTextArea rulesArea = textArea();
    private final JScrollPane boardScroll;
    private final JLabel detailHeading = new JLabel("Select a tile");
    private final JProgressBar progressBar = new JProgressBar();
    private final JButton eligibleToggle = new JButton("Eligible items ▾");
    private final JScrollPane eligibleScroll;
    private boolean eligibleItemsInline;
    private final ComponentAdapter boardViewportResizeListener = new ComponentAdapter()
    {
        @Override public void componentResized(ComponentEvent event)
        {
            updateEligibleItemsLayout();
        }
    };
    private int selectedTileId = -1;
    private JsonArray displayedEligibleItems;
    private boolean eligibleExpanded = true;
    private int selectedTab = 0;
    private int myTeamId = -1;
    private final JPanel bountyList = verticalPanel();
    private JsonArray boards = new JsonArray();
    private JsonArray bounties = new JsonArray();
    private JsonObject competition;
    private final Map<Integer, String> tileNames = new HashMap<>();
    private int firstColumn;
    private int selectedSectionId = -1;
    private Instant serverTime;
    private Instant receivedAt;
    private Integer competitionId;
    private final Timer timer;

    public SoloArmyBingoPanel(Runnable refreshAction, ItemManager itemManager, Consumer<String> bountyNotifier,
        SkillIconManager skillIconManager)
    {
        super(false);
        this.itemManager = itemManager;
        this.bountyNotifier = bountyNotifier;
        skillingPanel = new SkillingPanel(skillIconManager);
        skillingScroll = new JScrollPane(skillingPanel);
        setLayout(new BorderLayout(0, 5));
        JPanel top = new JPanel(new GridLayout(0, 1, 0, 3));
        for (JLabel label : new JLabel[] {heading, eventTimer})
        {
            label.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 4));
            top.add(label);
        }
        JPanel syncRow = new JPanel(new BorderLayout(4, 0));
        syncRow.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 4));
        syncRow.add(status, BorderLayout.CENTER);
        personalPoints.setForeground(new Color(239, 188, 83));
        personalPoints.setVisible(false);
        syncRow.add(personalPoints, BorderLayout.EAST);
        top.add(syncRow);
        JButton refresh = new JButton("Refresh from website");
        refresh.addActionListener(e -> refreshAction.run());
        JPanel refreshRow = new JPanel(new BorderLayout(4, 0));
        refreshRow.add(refresh, BorderLayout.CENTER);
        JButton rulesButton = new JButton("Rules");
        rulesButton.setFocusable(false);
        rulesButton.setToolTipText("Read the Solo Army Bingo rules");
        rulesButton.addActionListener(e -> tabs.setSelectedIndex(RULES_TAB_INDEX));
        navigationButtons[RULES_TAB_INDEX] = rulesButton;
        refreshRow.add(rulesButton, BorderLayout.EAST);
        top.add(refreshRow);
        add(top, BorderLayout.NORTH);

        tabs.setFont(tabs.getFont().deriveFont(Font.BOLD, 11f));
        tabs.setBackground(new Color(38, 38, 38));
        tabs.setForeground(new Color(220, 220, 220));
        tabs.setBorder(BorderFactory.createEmptyBorder());
        // Hide native tab headers; use real buttons outside the tabbed pane.
        tabs.setUI(new BasicTabbedPaneUI()
        {
            @Override
            protected int calculateTabAreaHeight(int tabPlacement, int horizontalRunCount, int maxTabHeight)
            {
                return 0;
            }

            @Override
            protected int calculateTabAreaWidth(int tabPlacement, int verticalRunCount, int maxTabWidth)
            {
                return 0;
            }
        });
        tabs.setFocusable(false);
        JPanel board = new JPanel(new BorderLayout(0, 6));
        JPanel boardTop = new JPanel(new BorderLayout());
        boardTop.add(sections, BorderLayout.NORTH);
        pager.add(previous);
        pager.add(page);
        pager.add(next);
        boardTop.add(pager, BorderLayout.SOUTH);
        board.add(boardTop, BorderLayout.NORTH);
        JPanel boardContent = new JPanel(new BorderLayout(0, 6))
        {
            @Override
            public Dimension getPreferredSize()
            {
                Dimension preferred = super.getPreferredSize();
                // Tile details must never determine the scrollable board width.
                return new Dimension(215, preferred.height);
            }
        };
        // FlowLayout respects the grid's fixed preferred width; BorderLayout.NORTH
        // stretches it to the width requested by the selected tile details.
        JPanel fixedGridHolder = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 0));
        fixedGridHolder.add(boardGrid);
        JPanel boardStack = new JPanel();
        boardStack.setLayout(new BoxLayout(boardStack, BoxLayout.Y_AXIS));
        fixedGridHolder.setAlignmentX(Component.CENTER_ALIGNMENT);
        boardStack.add(fixedGridHolder);
        details.setLayout(new BorderLayout(0, 4));
        details.setBorder(BorderFactory.createEmptyBorder(8, 3, 3, 3));
        JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        detailHeading.setFont(detailHeading.getFont().deriveFont(Font.BOLD, 13f));
        detailHeading.setAlignmentX(Component.LEFT_ALIGNMENT);
        tileSummary.setAlignmentX(Component.LEFT_ALIGNMENT);
        progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 8));
        progressBar.setPreferredSize(new Dimension(180, 7));
        progressBar.setStringPainted(false);
        progressBar.setForeground(new Color(75, 157, 94));
        summary.add(detailHeading);
        summary.add(Box.createVerticalStrut(4));
        summary.add(tileSummary);
        summary.add(Box.createVerticalStrut(5));
        summary.add(progressBar);
        summary.add(Box.createVerticalStrut(4));
        eligibleToggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        eligibleToggle.setFocusable(false);
        eligibleToggle.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        eligibleScroll = new JScrollPane(eligibleItems);
        eligibleToggle.addActionListener(e -> {
            eligibleExpanded = !eligibleExpanded;
            eligibleToggle.setText(eligibleExpanded ? "Eligible items ▴" : "Eligible items ▾");
            updateEligibleItemsLayout();
        });
        summary.add(eligibleToggle);
        details.add(summary, BorderLayout.NORTH);
        eligibleItems.setLayout(new BoxLayout(eligibleItems, BoxLayout.Y_AXIS));
        eligibleScroll.setPreferredSize(new Dimension(200, 130));
        eligibleScroll.setBorder(BorderFactory.createEmptyBorder());
        details.add(eligibleScroll, BorderLayout.CENTER);
        details.setVisible(false);
        details.setAlignmentX(Component.CENTER_ALIGNMENT);
        details.setMaximumSize(new Dimension(BOARD_WIDTH, TILE_DETAILS_HEIGHT));
        details.setPreferredSize(new Dimension(BOARD_WIDTH, TILE_DETAILS_HEIGHT));
        boardStack.add(details);
        boardContent.add(boardStack, BorderLayout.NORTH);
        boardScroll = new JScrollPane(boardContent);
        boardScroll.setBorder(BorderFactory.createEmptyBorder());
        boardScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        // Reserve scrollbar width even before tile details become scrollable.
        // Otherwise the centered grid jumps horizontally on selection.
        boardScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        boardScroll.getVerticalScrollBar().setUnitIncrement(16);
        boardScroll.getViewport().addComponentListener(boardViewportResizeListener);
        skillingScroll.setBorder(BorderFactory.createEmptyBorder());
        skillingScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        skillingScroll.getVerticalScrollBar().setUnitIncrement(16);
        boardView.add(boardScroll, "board");
        boardView.add(skillingScroll, "skilling");
        board.add(boardView, BorderLayout.CENTER);
        tabs.addTab("Board", board);
        tabs.addTab("Bounties", new JScrollPane(bountyList));
        JScrollPane standingsScroll = new JScrollPane(standingsList);
        standingsScroll.setBorder(BorderFactory.createEmptyBorder());
        standingsScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        tabs.addTab("Standings", standingsScroll);
        JScrollPane dropsScroll = new JScrollPane(dropsList);
        dropsScroll.setBorder(BorderFactory.createEmptyBorder());
        dropsScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        tabs.addTab("Drops", dropsScroll);
        rulesArea.setFont(status.getFont());
        rulesArea.setMargin(new Insets(8, 8, 8, 8));
        rulesArea.setText(RULES_UNAVAILABLE);
        rulesArea.setCaretPosition(0);
        JScrollPane rulesScroll = new JScrollPane(rulesArea);
        rulesScroll.setBorder(BorderFactory.createEmptyBorder());
        rulesScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        rulesScroll.getVerticalScrollBar().setUnitIncrement(16);
        tabs.addTab("Rules", rulesScroll);
        JPanel navigation = new JPanel(new GridLayout(2, 2, 8, 8));
        navigation.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        navigation.setBackground(new Color(31, 31, 31));
        // Visual order matches the user's preferred layout.
        int[] order = {0, 1, 2, 3};
        for (int index : order)
        {
            JButton button = new JButton(tabs.getTitleAt(index));
            navigationButtons[index] = button;
            button.setFont(button.getFont().deriveFont(Font.BOLD, 11f));
            button.setFocusable(false);
            button.setOpaque(true);
            button.setContentAreaFilled(true);
            button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(76, 76, 76), 1),
                BorderFactory.createEmptyBorder(7, 3, 7, 3)));
            button.addActionListener(e -> tabs.setSelectedIndex(index));
            navigation.add(button);
        }
        JPanel contentWithNavigation = new JPanel(new BorderLayout());
        contentWithNavigation.add(navigation, BorderLayout.NORTH);
        contentWithNavigation.add(tabs, BorderLayout.CENTER);
        add(contentWithNavigation, BorderLayout.CENTER);
        updateTabButtons();
        tabs.addChangeListener(e -> {
            updateTabButtons();
            if (tabs.getSelectedIndex() != selectedTab)
            {
                selectedTab = tabs.getSelectedIndex();
                SwingUtilities.invokeLater(() -> {
                    Component view = tabs.getSelectedComponent();
                    if (view == rulesScroll) return;
                    if (view instanceof JScrollPane) ((JScrollPane) view).getVerticalScrollBar().setValue(0);
                    else if (view == board)
                    {
                        if (skillingSelected) skillingPanel.collapseAll();
                        (skillingSelected ? skillingScroll : boardScroll).getVerticalScrollBar().setValue(0);
                    }
                });
            }
        });

        sections.addActionListener(e -> {
            // Updating the combo box model fires action events too. Only an
            // actual board change should reset the current tile/page/scroll.
            if (refreshingSections) return;
            int index = sections.getSelectedIndex();
            boolean wasSkilling = skillingSelected;
            skillingSelected = skillingAvailable && index == boards.size();
            showBoardView();
            if (skillingSelected)
            {
                if (iconRefreshTimer != null) iconRefreshTimer.stop();
                if (!wasSkilling)
                {
                    skillingPanel.collapseAll();
                    skillingScroll.getVerticalScrollBar().setValue(0);
                }
                return;
            }
            if (index >= 0 && index < boards.size())
            {
                int id = integer(boards.get(index).getAsJsonObject(), "id", -1);
                if (id != selectedSectionId)
                {
                    firstColumn = 0;
                    clearTileSelection();
                    SwingUtilities.invokeLater(() -> boardScroll.getVerticalScrollBar().setValue(0));
                }
                selectedSectionId = id;
            }
            showSection();
            if (wasSkilling && index >= 0 && index < boards.size())
            {
                JsonObject tile = findSelectedTile(boards.get(index).getAsJsonObject(), selectedTileId);
                if (tile != null) showTile(tile);
            }
        });
        previous.addActionListener(e -> { firstColumn = Math.max(0, firstColumn - VIEW_COLS); showSection(); });
        next.addActionListener(e -> { firstColumn += VIEW_COLS; showSection(); });
        timer = new Timer(1000, e -> updateTimers());
        timer.start();
    }

    public void dispose()
    {
        disposed = true;
        boardScroll.getViewport().removeComponentListener(boardViewportResizeListener);
        timer.stop();
        if (iconRefreshTimer != null) iconRefreshTimer.stop();
    }

    public void resetSession()
    {
        SwingUtilities.invokeLater(() -> {
            if (disposed) return;
            if (iconRefreshTimer != null) iconRefreshTimer.stop();
            bountyBaselineReady = false;
            announcedBounties.clear();
            previousActiveBounties.clear();
            competition = null;
            competitionId = null;
            serverTime = null;
            receivedAt = null;
            boards = new JsonArray();
            bounties = new JsonArray();
            skillChallenges = new JsonArray();
            skillingSelected = false;
            updateSkilling(Instant.now(), true);
            showBoardView();
            tileNames.clear();
            sections.removeAllItems();
            boardGrid.removeAll();
            boardGrid.revalidate();
            boardGrid.repaint();
            clearTileSelection();
            selectedSectionId = -1;
            firstColumn = 0;
            tileById.clear();
            personalPoints.setVisible(false);
            personalPoints.setText("");
            personalPoints.setToolTipText(null);
            dropsList.removeAll();
            dropsList.revalidate();
            dropsList.repaint();
            updateRulesText(rulesArea, RULES_UNAVAILABLE);
            status.setText("Waiting for login");
        });
    }

    public void showStatus(String message)
    {
        SwingUtilities.invokeLater(() -> { if (!disposed) status.setText(message); });
    }

    public void showState(JsonObject state)
    {
        SwingUtilities.invokeLater(() -> { if (!disposed) applyState(state); });
    }

    private void applyState(JsonObject state)
    {
        if (integer(state, "schema_version", -1) != 1)
        {
            status.setText("Unsupported state schema");
            return;
        }
        updateRulesText(rulesArea, rulesText(state));
        if (!bool(state, "active"))
        {
            if (iconRefreshTimer != null) iconRefreshTimer.stop();
            bountyBaselineReady = false;
            announcedBounties.clear();
            previousActiveBounties.clear();
            competition = null;
            competitionId = null;
            serverTime = null;
            receivedAt = null;
            boards = new JsonArray();
            bounties = new JsonArray();
            skillChallenges = new JsonArray();
            skillingSelected = false;
            updateSkilling(Instant.now(), true);
            showBoardView();
            tileNames.clear();
            sections.removeAllItems();
            boardGrid.removeAll();
            boardGrid.revalidate();
            boardGrid.repaint();
            clearTileSelection();
            selectedSectionId = -1;
            firstColumn = 0;
            tileById.clear();
            heading.setText("Solo Army Bingo");
            standingsList.removeAll();
            dropsList.removeAll();
            bountyList.removeAll();
            personalPoints.setVisible(false);
            personalPoints.setText("");
            personalPoints.setToolTipText(null);
            status.setText("Synced · No active Bingo");
            updateTimers();
            return;
        }
        competition = object(state, "competition");
        int newCompetitionId = integer(competition, "id", -1);
        if (competitionId == null || competitionId != newCompetitionId)
        {
            if (iconRefreshTimer != null) iconRefreshTimer.stop();
            bountyBaselineReady = false;
            announcedBounties.clear();
            previousActiveBounties.clear();
            selectedSectionId = -1;
            clearTileSelection();
            firstColumn = 0;
            skillingSelected = false;
            skillingScroll.getVerticalScrollBar().setValue(0);
        }
        competitionId = newCompetitionId;
        JsonObject team = object(state, "my_team");
        myTeamId = integer(team, "id", -1);
        String ownPoints = string(state, "personal_points");
        String formattedOwnPoints = formatPoints(ownPoints);
        personalPoints.setText("Personal: " + formattedOwnPoints);
        personalPoints.setVisible(!"—".equals(formattedOwnPoints));
        personalPoints.setToolTipText(personalPoints.isVisible() ? "Personal points: " + ownPoints : null);
        heading.setText(shorten(string(competition, "name"), 26) + " · " + (team == null ? "No team" : shorten(string(team, "name"), 15)));
        serverTime = parseTime(string(state, "server_time"));
        receivedAt = Instant.now();
        boards = array(state, "sections");
        bounties = array(state, "bounties");
        skillChallenges = array(state, "skill_challenges");
        updateSkilling(serverTime == null ? receivedAt : serverTime, true);
        tileNames.clear();
        tileById.clear();
        itemNames.clear();
        for (JsonElement board : boards)
        {
            for (JsonElement tile : array(board.getAsJsonObject(), "tiles"))
            {
                JsonObject t = tile.getAsJsonObject();
                tileNames.put(integer(t, "id", -1), string(t, "name"));
                tileById.put(integer(t, "id", -1), t);
                for (JsonElement item : array(t, "items"))
                {
                    JsonObject entry = item.getAsJsonObject();
                    itemNames.put(integer(entry, "item_id", -1), string(entry, "name"));
                }
            }
        }
        int oldId = selectedSectionId;
        int oldBoardScroll = boardScroll.getVerticalScrollBar().getValue();
        int oldItemsScroll = eligibleScroll.getVerticalScrollBar().getValue();
        int selectedIndex = preferredBoardIndex(boards, oldId);
        JsonObject selectedBoard = selectedIndex < 0 ? null : boards.get(selectedIndex).getAsJsonObject();
        int nextId = integer(selectedBoard, "id", -1);
        boolean sameBoard = oldId >= 0 && nextId == oldId;
        if (!sameBoard)
        {
            firstColumn = 0;
            clearTileSelection();
        }
        selectedSectionId = nextId;
        rebuildSectionChoices(selectedIndex);

        // A selected tile must still belong to the currently visible board.
        // Never restore data for a board/tile which the server has removed.
        JsonObject selectedTile = findSelectedTile(selectedBoard, selectedTileId);
        if (selectedTile == null && selectedTileId >= 0) clearTileSelection();
        showSection();
        if (selectedTile != null && !skillingSelected) showTile(selectedTile);
        restoreBoardScroll(sameBoard ? oldBoardScroll : 0,
            selectedTile != null ? oldItemsScroll : 0);
        showStandings(array(state, "teams"));
        showDrops(array(state, "recent_drops"));
        updateTimers();
        status.setText("Synced · " + DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(receivedAt));
    }

    static int preferredBoardIndex(JsonArray boards, int previousBoardId)
    {
        for (int i = 0; previousBoardId >= 0 && i < boards.size(); i++)
        {
            if (integer(boards.get(i).getAsJsonObject(), "id", -1) == previousBoardId) return i;
        }
        return boards.size() == 0 ? -1 : 0;
    }

    static JsonObject findSelectedTile(JsonObject board, int tileId)
    {
        if (tileId < 0) return null;
        for (JsonElement entry : array(board, "tiles"))
        {
            JsonObject tile = entry.getAsJsonObject();
            if (integer(tile, "id", -1) == tileId && !tileLocked(tile)) return tile;
        }
        return null;
    }

    private void clearTileSelection()
    {
        selectedTileId = -1;
        displayedEligibleItems = null;
        details.setVisible(false);
        eligibleItems.removeAll();
    }

    private void restoreBoardScroll(int boardOffset, int itemsOffset)
    {
        final Instant sync = receivedAt;
        final int boardId = selectedSectionId;
        final int tileId = selectedTileId;
        final int pageStart = firstColumn;
        SwingUtilities.invokeLater(() ->
        {
            // Layout may have changed; restore positions after Swing revalidates.
            // Do not override a newer sync or a subsequent user navigation.
            if (disposed || sync != receivedAt || boardId != selectedSectionId
                || tileId != selectedTileId || pageStart != firstColumn) return;
            boardScroll.validate();
            eligibleScroll.validate();
            boardScroll.getVerticalScrollBar().setValue(boardOffset);
            if (!eligibleItemsInline) eligibleScroll.getVerticalScrollBar().setValue(itemsOffset);
        });
    }

    private void updateTabButtons()
    {
        for (int i = 0; i < navigationButtons.length; i++)
        {
            JButton button = navigationButtons[i];
            if (button == null) continue;
            boolean active = i == tabs.getSelectedIndex();
            button.setBackground(active ? new Color(81, 81, 81) : new Color(48, 48, 48));
            button.setForeground(active ? Color.WHITE : new Color(218, 218, 218));
        }
    }

    private void showSection()
    {
        if (iconRefreshTimer != null) iconRefreshTimer.stop();
        if (skillingSelected) return;
        Map<JButton, Integer> visibleItemIcons = new HashMap<>();
        boardGrid.removeAll();
        int index = sections.getSelectedIndex();
        if (index < 0 || index >= boards.size())
        {
            pager.setVisible(false);
            boardGrid.revalidate();
            boardGrid.repaint();
            return;
        }
        JsonObject section = boards.get(index).getAsJsonObject();
        int rows = Math.max(1, Math.min(MAX_DIMENSION, integer(section, "rows", 1)));
        int cols = Math.max(1, Math.min(MAX_DIMENSION, integer(section, "cols", 1)));
        firstColumn = Math.min(firstColumn, ((cols - 1) / VIEW_COLS) * VIEW_COLS);
        int visible = Math.min(VIEW_COLS, cols - firstColumn);
        page.setText("Cols " + (firstColumn + 1) + "–" + (firstColumn + visible) + "/" + cols);
        pager.setVisible(cols > VIEW_COLS);
        previous.setEnabled(firstColumn > 0);
        next.setEnabled(firstColumn + VIEW_COLS < cols);
        // Keep the board within RuneLite's narrow sidebar, including the vertical
        // scrollbar width. A selected tile must not change these dimensions.
        final int tileSize = visible <= 3 ? 66 : visible == 4 ? 49 : 39;
        final int tileGap = 3;
        boardGrid.setLayout(new GridLayout(rows, visible, tileGap, tileGap));
        Dimension gridSize = new Dimension(visible * tileSize + Math.max(0, visible - 1) * tileGap,
            rows * tileSize + Math.max(0, rows - 1) * tileGap);
        boardGrid.setPreferredSize(gridSize);
        boardGrid.setMinimumSize(gridSize);
        boardGrid.setMaximumSize(gridSize);
        Map<Integer, JsonObject> tiles = new HashMap<>();
        for (JsonElement element : array(section, "tiles"))
        {
            JsonObject tile = element.getAsJsonObject();
            int row = integer(tile, "row", -1), col = integer(tile, "col", -1);
            if (row >= 0 && row < rows && col >= 0 && col < cols) tiles.put(row * cols + col, tile);
        }
        for (int row = 0; row < rows; row++)
        {
            for (int col = firstColumn; col < firstColumn + visible; col++)
            {
                JsonObject tile = tiles.get(row * cols + col);
                JButton button = new JButton();
                button.setPreferredSize(new Dimension(tileSize, tileSize));
                button.setFocusable(false);
                button.setMargin(new java.awt.Insets(1, 1, 1, 1));
                if (tile == null)
                {
                    button.setEnabled(false);
                    boardGrid.add(button);
                    continue;
                }
                if (tileLocked(tile))
                {
                    // Preserve the grid position without making locked details
                    // selectable. Hidden tiles have no item data in the API.
                    int itemId = representativeItem(tile);
                    BufferedImage image = null;
                    if (itemId > 0)
                    {
                        try { image = itemManager.getImage(itemId); }
                        catch (RuntimeException ignored) { }
                        visibleItemIcons.put(button, itemId);
                    }
                    ImageIcon lockedIcon = lockedTileIcon(image);
                    button.setIcon(lockedIcon);
                    button.setDisabledIcon(lockedIcon);
                    button.setBackground(new Color(36, 36, 36));
                    button.setBorder(BorderFactory.createLineBorder(new Color(65, 65, 65), 1));
                    button.setOpaque(true);
                    button.setEnabled(false);
                    button.setToolTipText(lockedTileTooltip(tile));
                    boardGrid.add(button);
                    continue;
                }
                int progress = integer(tile, "my_team_progress", 0);
                int required = Math.max(1, integer(tile, "required_count", 1));
                // Progress and bounty are independent visual signals. The requirement
                // is met at required_count; green is reserved for a reached cap.
                int cap = integer(tile, "max_claims", 0);
                boolean capped = cap > 0 && progress >= cap;
                boolean complete = progress >= required;
                boolean bounty = activeBounty(integer(tile, "id", -1)) != null;
                int itemId = representativeItem(tile);
                if (itemId > 0)
                {
                    try { button.setIcon(new ImageIcon(itemManager.getImage(itemId)));
                        visibleItemIcons.put(button, itemId); }
                    catch (RuntimeException ignored) { button.setText(String.valueOf(row * cols + col + 1)); }
                }
                else button.setText(String.valueOf(row * cols + col + 1));
                button.setBackground(capped ? new Color(46, 108, 68)
                    : complete ? new Color(145, 104, 38) : new Color(55, 55, 55));
                // A gold outline marks a live bounty without obscuring progress.
                button.setBorder(bounty
                    ? BorderFactory.createLineBorder(new Color(218, 165, 55), 2)
                    : BorderFactory.createLineBorder(new Color(65, 65, 65), 1));
                button.setOpaque(true);
                button.setToolTipText(string(tile, "name") + " · " + tileProgressText(tile, progress)
                    + (bounty ? " · BOUNTY" : ""));
                button.addActionListener(e -> showTile(tile));
                // Native button selection/focus feedback is enough; do not add a
                // delayed blue outline when the tile details are refreshed.
                boardGrid.add(button);
            }
        }
        boardGrid.revalidate();
        boardGrid.repaint();
        updateEligibleItemsLayout();
        // RuneLite item sprites can become available after the first board paint.
        // Re-request icons for this specific set of buttons for a short bounded period.
        // All Swing updates run on the EDT; stop on board switch or plugin disposal.
        if (!visibleItemIcons.isEmpty())
        {
            final int[] attempts = {0};
            iconRefreshTimer = new Timer(500, e -> {
                if (disposed || ++attempts[0] >= 12)
                {
                    ((Timer) e.getSource()).stop();
                    return;
                }
                for (Map.Entry<JButton, Integer> entry : visibleItemIcons.entrySet())
                {
                    JButton button = entry.getKey();
                    if (button.getParent() != boardGrid) continue;
                    try
                    {
                        java.awt.image.BufferedImage image = itemManager.getImage(entry.getValue());
                        if (image != null)
                        {
                            if (button.isEnabled()) button.setIcon(new ImageIcon(image));
                            else
                            {
                                ImageIcon lockedIcon = lockedTileIcon(image);
                                button.setIcon(lockedIcon);
                                button.setDisabledIcon(lockedIcon);
                            }
                            button.repaint();
                        }
                    }
                    catch (RuntimeException ignored)
                    {
                        // Item definitions may not yet be ready.
                    }
                }
            });
            iconRefreshTimer.start();
        }
    }

    private void showTile(JsonObject tile)
    {
        if (tileLocked(tile)) return;
        int nextTileId = integer(tile, "id", -1);
        boolean sameTile = selectedTileId == nextTileId && details.isVisible();
        selectedTileId = nextTileId;
        detailHeading.setText(shorten(string(tile, "name"), 30));
        int completed = Math.max(0, integer(tile, "my_team_progress", 0));
        int required = Math.max(1, integer(tile, "required_count", 1));
        int cap = integer(tile, "max_claims", 0);
        int progressMaximum = cap > 0 ? cap : required;
        progressBar.setMaximum(progressMaximum);
        progressBar.setValue(Math.min(progressMaximum, completed));
        StringBuilder sb = new StringBuilder("<html>");
        sb.append("Progress: ").append(tileProgressText(tile, completed));
        sb.append(" · ").append(integer(tile, "points", 0)).append(" pts/item");
        if (cap > 0 && cap != required) sb.append("<br>Target: ").append(required);
        else if (cap <= 0) sb.append("<br>Target: ").append(required).append(" · No cap");
        JsonObject bounty = activeBounty(integer(tile, "id", -1));
        if (bounty != null) sb.append(" · Bounty ").append(formatMultiplier(bounty)).append("×");
        // A fixed text width prevents a long bounty/detail line from expanding the board grid.
        tileSummary.setText(sb.append("</html>").toString());
        tileSummary.setPreferredSize(new Dimension(195, 40));
        tileSummary.setMaximumSize(new Dimension(195, 40));
        JsonArray items = array(tile, "items");
        if (!sameTile || !items.equals(displayedEligibleItems))
        {
            eligibleItems.removeAll();
            for (JsonElement element : items)
            {
                JsonObject item = element.getAsJsonObject();
                eligibleItems.add(itemRow(integer(item, "item_id", -1), string(item, "name"), ""));
            }
            if (items.size() == 0) eligibleItems.add(new JLabel("No eligible items listed"));
            displayedEligibleItems = items;
            eligibleItems.revalidate();
            eligibleItems.repaint();
        }
        if (!sameTile) eligibleScroll.getVerticalScrollBar().setValue(0);
        eligibleToggle.setText("Eligible items (" + items.size() + ") " + (eligibleExpanded ? "▴" : "▾"));
        details.setVisible(true);
        updateEligibleItemsLayout();
        boardGrid.repaint();
    }

    static boolean tileLocked(JsonObject tile)
    {
        // Older API responses do not include lock metadata.
        return bool(tile, "locked");
    }

    static String lockedTileTooltip(JsonObject tile)
    {
        String prerequisite = string(tile, "unlock_after_section_name");
        return "Locked · Unlock " + (prerequisite.isEmpty() ? "the required board" : prerequisite) + " first";
    }

    static ImageIcon lockedTileIcon(BufferedImage item)
    {
        // Draw only within our own sidebar. A concealed tile has no item sprite;
        // a dimmed tile retains its sprite beneath a high-contrast lock.
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = icon.createGraphics();
        try
        {
            if (item != null && item.getWidth() > 0 && item.getHeight() > 0)
            {
                double scale = Math.min(1.0, Math.min(30.0 / item.getWidth(), 30.0 / item.getHeight()));
                int width = Math.max(1, (int) Math.round(item.getWidth() * scale));
                int height = Math.max(1, (int) Math.round(item.getHeight() * scale));
                g.setComposite(AlphaComposite.SrcOver.derive(0.28f));
                g.drawImage(item, (32 - width) / 2, (32 - height) / 2, width, height, null);
                g.setComposite(AlphaComposite.SrcOver);
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(2f));
            g.setColor(new Color(208, 208, 208));
            g.drawRoundRect(11, 6, 10, 13, 9, 9);
            g.fillRoundRect(8, 15, 16, 12, 3, 3);
            g.setColor(new Color(52, 52, 52));
            g.fillOval(14, 18, 4, 4);
            g.fillRect(15, 21, 2, 3);
        }
        finally
        {
            g.dispose();
        }
        return new ImageIcon(icon);
    }

    static String tileProgressText(JsonObject tile, int completed)
    {
        int cap = integer(tile, "max_claims", 0);
        return completed + (cap > 0 ? "/" + cap : "");
    }

    static boolean shouldInlineEligibleItems(int viewportHeight, int gridHeight)
    {
        return viewportHeight > 0 && viewportHeight < gridHeight + TILE_DETAILS_HEIGHT;
    }

    private void updateEligibleItemsLayout()
    {
        if (disposed || !details.isVisible()) return;

        // Only use the independent item scrollbar when the grid and the normal
        // details panel both fit within the board viewport. Otherwise make the
        // items part of the outer scrollable content, with no nested scroll pane.
        boolean inline = shouldInlineEligibleItems(boardScroll.getViewport().getExtentSize().height,
            boardGrid.getPreferredSize().height);
        if (inline != eligibleItemsInline)
        {
            if (inline)
            {
                details.remove(eligibleScroll);
                eligibleScroll.setViewportView(null);
                details.add(eligibleItems, BorderLayout.CENTER);
            }
            else
            {
                details.remove(eligibleItems);
                eligibleScroll.setViewportView(eligibleItems);
                details.add(eligibleScroll, BorderLayout.CENTER);
            }
            eligibleItemsInline = inline;
        }

        eligibleItems.setVisible(eligibleExpanded);
        eligibleScroll.setVisible(eligibleExpanded && !inline);
        if (inline || !eligibleExpanded)
        {
            // Let the entire item list (or just the collapsed summary) determine
            // the content height. Keep the existing fixed sidebar width.
            details.setPreferredSize(null);
            details.setMaximumSize(new Dimension(BOARD_WIDTH, Integer.MAX_VALUE));
        }
        else
        {
            details.setPreferredSize(new Dimension(BOARD_WIDTH, TILE_DETAILS_HEIGHT));
            details.setMaximumSize(new Dimension(BOARD_WIDTH, TILE_DETAILS_HEIGHT));
        }
        details.revalidate();
        details.repaint();
        boardScroll.revalidate();
    }

    private JPanel itemRow(int itemId, String title, String subtitle)
    {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setBorder(BorderFactory.createEmptyBorder(5, 4, 5, 4));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 54));
        if (itemId > 0)
        {
            try { row.add(new JLabel(new ImageIcon(itemManager.getImage(itemId))), BorderLayout.WEST); }
            catch (RuntimeException ignored) { /* Unknown item IDs should not break the panel. */ }
        }
        JLabel text = new JLabel("<html><b>" + escape(shorten(title, 34)) + "</b>"
            + (subtitle.isEmpty() ? "" : "<br><font color='#AAAAAA'>" + escape(subtitle) + "</font>") + "</html>");
        row.add(text, BorderLayout.CENTER);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    private static JPanel verticalPanel()
    {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        return panel;
    }

    /** Keep rows within the visible sidebar, even with long names. */
    private static final class SidebarList extends JPanel implements Scrollable
    {
        private SidebarList()
        {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        @Override public Dimension getPreferredScrollableViewportSize()
        {
            return new Dimension(215, getPreferredSize().height);
        }

        @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
        {
            return 16;
        }

        @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
        {
            return Math.max(16, visible.height - 16);
        }

        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static BigDecimal standingPoints(JsonObject team)
    {
        try { return new BigDecimal(string(team, "points")); }
        catch (NumberFormatException e) { return null; }
    }

    static List<JsonObject> orderedTeams(JsonArray teams)
    {
        List<JsonObject> ordered = new ArrayList<>();
        for (JsonElement element : teams)
        {
            if (element.isJsonObject()) ordered.add(element.getAsJsonObject());
        }
        // Compare exact server totals; display rounding must not affect ranking.
        // Stable sorting retains the server's order when totals are equal.
        ordered.sort(Comparator.comparing(SoloArmyBingoPanel::standingPoints,
            Comparator.nullsLast(Comparator.reverseOrder())));
        return ordered;
    }

    static String formatStandingPoints(JsonObject team)
    {
        return formatPoints(string(team, "points"));
    }

    static String formatPoints(String value)
    {
        try { return new BigDecimal(value).setScale(0, RoundingMode.HALF_UP).toPlainString(); }
        catch (NumberFormatException e) { return "—"; }
    }

    static Color teamDisplayColor(String value)
    {
        // Only accept the website's six-digit RGB colours. Never interpolate
        // arbitrary server-provided markup into a Swing HTML label.
        if (value != null && value.matches("#[0-9a-fA-F]{6}"))
        {
            return Color.decode(value);
        }
        return Color.LIGHT_GRAY;
    }

    private void showStandings(JsonArray teams)
    {
        standingsList.removeAll();
        List<JsonObject> ordered = orderedTeams(teams);
        standingsList.add(sectionTitle("TEAM STANDINGS · " + ordered.size() + " teams"));
        int rank = 0;
        for (JsonObject t : ordered)
        {
            int teamId = integer(t, "id", -1);
            boolean own = teamId >= 0 && teamId == myTeamId;
            JPanel row = new JPanel(new BorderLayout(6, 0));
            row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 3, 0, getBackground()),
                BorderFactory.createEmptyBorder(8, 7, 8, 10)));
            row.setBackground(own ? new Color(70, 58, 36) : new Color(48, 48, 48));
            row.setOpaque(true);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
            JLabel medal = new JLabel("#" + (rank + 1));
            medal.setForeground(rank == 0 ? new Color(239, 183, 73) : Color.LIGHT_GRAY);
            row.add(medal, BorderLayout.WEST);

            String fullName = string(t, "name");
            JPanel team = new JPanel(new BorderLayout());
            team.setOpaque(false);
            JLabel name = new JLabel();
            name.putClientProperty("html.disable", Boolean.TRUE);
            name.setText(fullName);
            name.setFont(name.getFont().deriveFont(Font.BOLD));
            name.setToolTipText("<html>" + escape(fullName) + "</html>");
            team.add(name, BorderLayout.CENTER);
            if (own)
            {
                JLabel ownLabel = new JLabel("Your team");
                ownLabel.setForeground(new Color(234, 196, 122));
                team.add(ownLabel, BorderLayout.SOUTH);
            }
            row.add(team, BorderLayout.CENTER);

            JPanel score = new JPanel(new BorderLayout());
            score.setOpaque(false);
            JLabel points = new JLabel(formatStandingPoints(t), JLabel.RIGHT);
            points.setFont(points.getFont().deriveFont(Font.BOLD));
            BigDecimal exactPoints = standingPoints(t);
            if (exactPoints != null)
            {
                score.setToolTipText(exactPoints.stripTrailingZeros().toPlainString() + " pts");
                points.setToolTipText(score.getToolTipText());
            }
            JLabel unit = new JLabel("pts", JLabel.RIGHT);
            unit.setForeground(new Color(170, 170, 170));
            score.add(points, BorderLayout.CENTER);
            score.add(unit, BorderLayout.SOUTH);
            row.add(score, BorderLayout.EAST);
            standingsList.add(row);
            rank++;
        }
        if (rank == 0) standingsList.add(new JLabel("No standings yet"));
        standingsList.revalidate();
        standingsList.repaint();
    }

    private static JLabel sectionTitle(String title)
    {
        JLabel label = new JLabel(title);
        label.setForeground(new Color(212, 174, 103));
        label.setBorder(BorderFactory.createEmptyBorder(10, 5, 9, 3));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private void showDrops(JsonArray claims)
    {
        dropsList.removeAll();
        dropsList.add(sectionTitle("RECENT ACCEPTED DROPS"));
        for (JsonElement element : claims)
        {
            JsonObject d = element.getAsJsonObject();
            int itemId = integer(d, "item_id", -1);
            String itemName = itemNames.getOrDefault(itemId, tileNames.getOrDefault(integer(d, "tile_id", -1), "Item"));
            String info = string(d, "player") + " · Qty " + integer(d, "quantity", 0) + " · +" + string(d, "points") + " pts";
            JPanel row = styledRow(itemId, itemName, info, false);
            String teamName = string(d, "team_name");
            if (!teamName.isEmpty())
            {
                JLabel teamLabel = new JLabel();
                teamLabel.putClientProperty("html.disable", Boolean.TRUE);
                teamLabel.setText("Team: " + teamName);
                teamLabel.setForeground(teamDisplayColor(string(d, "team_color")));
                teamLabel.setFont(teamLabel.getFont().deriveFont(Font.BOLD));
                teamLabel.setToolTipText("<html>" + escape(teamName) + "</html>");
                row.add(teamLabel, BorderLayout.SOUTH);
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 88));
            }
            dropsList.add(row);
        }
        if (claims.size() == 0) dropsList.add(new JLabel("No accepted drops yet"));
        dropsList.revalidate();
        dropsList.repaint();
    }

    private void showBoardView()
    {
        boardViewLayout.show(boardView, skillingSelected ? "skilling" : "board");
        if (skillingSelected) pager.setVisible(false);
    }

    private static final class SectionChoice
    {
        private final String name;
        private SectionChoice(String name) { this.name = name; }
        @Override public String toString() { return name; }
    }

    private void rebuildSectionChoices(int boardIndex)
    {
        // The extra option is addressed by index, not its name: a real
        // board may also happen to be named Skilling.
        skillingSelected = skillingAvailable && (skillingSelected || boards.size() == 0);
        refreshingSections = true;
        try
        {
            sections.removeAllItems();
            for (JsonElement board : boards)
                sections.addItem(new SectionChoice(string(board.getAsJsonObject(), "name")));
            if (skillingAvailable) sections.addItem(new SectionChoice(SKILLING_BOARD));
            sections.setSelectedIndex(skillingSelected ? boards.size() : boardIndex);
        }
        finally
        {
            refreshingSections = false;
        }
        showBoardView();
    }

    private void updateSkilling(Instant now, boolean rebuilding)
    {
        JsonArray visible = SkillingPanel.activeChallenges(skillChallenges, now);
        boolean available = visible.size() > 0;
        boolean availabilityChanged = available != skillingAvailable;
        int scroll = skillingScroll.getVerticalScrollBar().getValue();
        boolean changed = skillingPanel.setChallenges(visible);
        skillingAvailable = available;
        if (!available) skillingSelected = false;
        if (availabilityChanged && !rebuilding)
        {
            int index = preferredBoardIndex(boards, selectedSectionId);
            rebuildSectionChoices(index);
            if (!skillingSelected)
            {
                showSection();
                JsonObject board = index < 0 ? null : boards.get(index).getAsJsonObject();
                JsonObject tile = findSelectedTile(board, selectedTileId);
                if (tile != null) showTile(tile);
            }
        }
        if (!available)
        {
            skillingScroll.getVerticalScrollBar().setValue(0);
        }
        else if (changed && skillingSelected)
        {
            SwingUtilities.invokeLater(() -> {
                if (!disposed && skillingSelected && skillingPanel.matchesChallenges(visible))
                {
                    skillingScroll.validate();
                    skillingScroll.getVerticalScrollBar().setValue(scroll);
                }
            });
        }
    }

    private void updateTimers()
    {
        Instant now = serverTime != null && receivedAt != null ? serverTime.plus(Duration.between(receivedAt, Instant.now())) : Instant.now();
        if (receivedAt != null && Duration.between(receivedAt, Instant.now()).toMinutes() >= 3
            && status.getText().startsWith("Synced"))
        {
            status.setText("Stale data · last synced " + DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(receivedAt));
        }
        updateSkilling(now, false);
        Instant end = parseTime(string(competition, "end_at"));
        Instant startEvent = parseTime(string(competition, "start_at"));
        eventTimer.setText(startEvent != null && startEvent.isAfter(now)
            ? "Event starts in: " + countdown(startEvent, now)
            : end == null ? "" : end.isAfter(now) ? "Event ends in: " + countdown(end, now) : "Event ended");
        bountyList.removeAll();
        bountyList.add(sectionTitle("BINGO BOUNTIES"));
        Set<Integer> priorActive = new HashSet<>(previousActiveBounties);
        Set<Integer> activeNow = new HashSet<>();
        for (JsonElement element : bounties)
        {
            JsonObject bounty = element.getAsJsonObject();
            if (tileLocked(tileById.get(integer(bounty, "tile_id", -1)))) continue;
            Instant start = parseTime(string(bounty, "start_at"));
            Instant finish = parseTime(string(bounty, "end_at"));
            if (start == null || finish == null || !finish.isAfter(now)) continue;
            boolean active = !start.isAfter(now);
            int bountyId = integer(bounty, "id", -1);
            if (active && bountyId >= 0)
            {
                activeNow.add(bountyId);
                if (bountyBaselineReady && !previousActiveBounties.contains(bountyId) && announcedBounties.add(bountyId))
                {
                    bountyNotifier.accept("Solo Army Bingo: " + formatMultiplier(bounty) + "× bounty started: "
                        + shorten(tileNames.getOrDefault(integer(bounty, "tile_id", -1), "Tile"), 60));
                }
            }
            String label = (active ? "ACTIVE " : "UPCOMING ") + formatMultiplier(bounty) + "× · "
                + tileNames.getOrDefault(integer(bounty, "tile_id", -1), "Tile")
                + " · " + countdown(active ? finish : start, now);
            int tileId = integer(bounty, "tile_id", -1);
            JsonObject tile = tileById.get(tileId);
            int iconId = tile == null ? -1 : representativeItem(tile);
            JPanel item = styledRow(iconId, tileNames.getOrDefault(tileId, "Tile"),
                (active ? "ACTIVE · Ends in " : "UPCOMING · Starts in ")
                + countdown(active ? finish : start, now), active);
            JLabel multiplierLine = new JLabel("  MULTIPLIER  " + formatMultiplier(bounty) + "×");
            multiplierLine.setForeground(new Color(239, 188, 83));
            multiplierLine.setFont(multiplierLine.getFont().deriveFont(Font.BOLD, 14f));
            JPanel footer = new JPanel();
            footer.setLayout(new BoxLayout(footer, BoxLayout.Y_AXIS));
            footer.setOpaque(false);
            if (!active)
            {
                JLabel duration = new JLabel("  Lasts for " + bountyDuration(start, finish));
                duration.setForeground(new Color(170, 170, 170));
                footer.add(duration);
            }
            footer.add(multiplierLine);
            item.add(footer, BorderLayout.SOUTH);
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, active ? 88 : 108));
            item.setToolTipText(label);
            if (tile != null)
            {
                item.setCursor(new java.awt.Cursor(java.awt.Cursor.HAND_CURSOR));
                item.addMouseListener(new java.awt.event.MouseAdapter()
                {
                    @Override public void mouseClicked(java.awt.event.MouseEvent e) { jumpToTile(tileId); }
                });
            }
            bountyList.add(item);
        }
        if (!bountyBaselineReady && competition != null)
        {
            // Bounties already active at initial sync are not new announcements.
            announcedBounties.addAll(activeNow);
            bountyBaselineReady = true;
        }
        previousActiveBounties.clear();
        previousActiveBounties.addAll(activeNow);
        boolean changed = !priorActive.equals(activeNow);
        if (changed && sections.getSelectedIndex() >= 0) showSection();
        if (bountyList.getComponentCount() == 1) bountyList.add(new JLabel("No active or upcoming bounties"));
        bountyList.revalidate();
        bountyList.repaint();
    }

    private JPanel styledRow(int itemId, String name, String info, boolean highlighted)
    {
        JPanel row = itemRow(itemId, name, info);
        row.setOpaque(true);
        row.setBackground(highlighted ? new Color(67, 54, 32) : new Color(48, 48, 48));
        row.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 3, 0, getBackground()),
            BorderFactory.createEmptyBorder(5, 5, 5, 5)));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 69));
        return row;
    }

    private void jumpToTile(int tileId)
    {
        for (int i = 0; i < boards.size(); i++)
        {
            JsonObject section = boards.get(i).getAsJsonObject();
            for (JsonElement entry : array(section, "tiles"))
            {
                JsonObject tile = entry.getAsJsonObject();
                if (integer(tile, "id", -1) != tileId || tileLocked(tile)) continue;
                tabs.setSelectedIndex(0);
                sections.setSelectedIndex(i);
                firstColumn = Math.max(0, integer(tile, "col", 0) / VIEW_COLS * VIEW_COLS);
                showSection();
                showTile(tile);
                SwingUtilities.invokeLater(() -> boardScroll.getVerticalScrollBar().setValue(0));
                return;
            }
        }
    }

    private JsonObject activeBounty(int tileId)
    {
        Instant now = serverTime != null && receivedAt != null ? serverTime.plus(Duration.between(receivedAt, Instant.now())) : Instant.now();
        for (JsonElement element : bounties)
        {
            JsonObject b = element.getAsJsonObject();
            Instant start = parseTime(string(b, "start_at")), end = parseTime(string(b, "end_at"));
            if (integer(b, "tile_id", -1) == tileId && start != null && end != null && !start.isAfter(now) && end.isAfter(now)) return b;
        }
        return null;
    }

    private static int representativeItem(JsonObject tile)
    {
        for (JsonElement element : array(tile, "items"))
        {
            int id = integer(element.getAsJsonObject(), "item_id", 0);
            if (id > 0) return id;
        }
        return 0;
    }

    private static String formatMultiplier(JsonObject bounty)
    {
        try { return new java.math.BigDecimal(string(bounty, "multiplier")).stripTrailingZeros().toPlainString(); }
        catch (NumberFormatException e) { return "1"; }
    }

    static String bountyDuration(Instant start, Instant finish)
    {
        long seconds = Math.max(0, Duration.between(start, finish).getSeconds());
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d",
            seconds / 3600, seconds % 3600 / 60, seconds % 60);
    }

    private static String countdown(Instant target, Instant now)
    {
        long seconds = Math.max(0, Duration.between(now, target).getSeconds());
        long days = seconds / 86400, hours = seconds % 86400 / 3600, mins = seconds % 3600 / 60, secs = seconds % 60;
        return days > 0 ? days + "d " + hours + "h " + mins + "m" : String.format("%02d:%02d:%02d", hours, mins, secs);
    }

    private static Instant parseTime(String value)
    {
        try { return value.isEmpty() ? null : OffsetDateTime.parse(value).toInstant(); }
        catch (RuntimeException e) { return null; }
    }

    private static JsonObject object(JsonObject obj, String key)
    {
        return obj != null && obj.has(key) && obj.get(key).isJsonObject() ? obj.getAsJsonObject(key) : null;
    }

    private static JsonArray array(JsonObject obj, String key)
    {
        return obj != null && obj.has(key) && obj.get(key).isJsonArray() ? obj.getAsJsonArray(key) : new JsonArray();
    }

    private static String string(JsonObject obj, String key)
    {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : ""; }
        catch (RuntimeException e) { return ""; }
    }

    private static int integer(JsonObject obj, String key, int fallback)
    {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsInt() : fallback; }
        catch (RuntimeException e) { return fallback; }
    }

    private static boolean bool(JsonObject obj, String key)
    {
        try { return obj != null && obj.has(key) && !obj.get(key).isJsonNull() && obj.get(key).getAsBoolean(); }
        catch (RuntimeException e) { return false; }
    }

    private static String shorten(String value, int length)
    {
        return value.length() <= length ? value : value.substring(0, length - 1) + "…";
    }

    private static String escape(String value)
    {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String rulesText(JsonObject state)
    {
        JsonElement value = state == null ? null : state.get("rules_text");
        // Older servers omit this field. Do not interpret non-string JSON as rules.
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            return RULES_UNAVAILABLE;
        String text = value.getAsString();
        return text.isBlank() ? "No Bingo rules have been published yet." : text;
    }

    static void updateRulesText(JTextArea area, String text)
    {
        // Do not reset the reading position on every 60-second state refresh.
        if (!text.equals(area.getText()))
        {
            area.setText(text);
            area.setCaretPosition(0);
        }
    }

    private static JTextArea textArea()
    {
        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }
}
