package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.HashSet;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.ImageIcon;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.Scrollable;
import net.runelite.api.Skill;
import net.runelite.client.game.SkillIconManager;

/** A read-only view of the team's cached WOM challenge progress. */
final class SkillingPanel extends JPanel implements Scrollable
{
    private static final Color MUTED = new Color(180, 180, 180);
    private static final Color GOLD = new Color(239, 188, 83);
    private static final Color GREEN = new Color(75, 157, 94);
    private JsonArray displayed = new JsonArray();
    private final Set<String> expandedGoals = new HashSet<>();
    private final SkillIconManager skillIcons;

    SkillingPanel(SkillIconManager skillIcons)
    {
        this.skillIcons = skillIcons;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(4, 5, 5, 5));
    }

    static JsonArray activeChallenges(JsonArray challenges, Instant now)
    {
        JsonArray result = new JsonArray();
        if (challenges == null) return result;
        for (JsonElement entry : challenges)
        {
            if (!entry.isJsonObject()) continue;
            JsonObject goal = entry.getAsJsonObject();
            Instant start = time(goal, "start_at");
            Instant end = time(goal, "end_at");
            if (start != null && end != null && !now.isBefore(start) && now.isBefore(end))
                result.add(goal);
        }
        return result;
    }

    boolean matchesChallenges(JsonArray challenges) { return displayed.equals(challenges); }

    boolean setChallenges(JsonArray challenges)
    {
        if (matchesChallenges(challenges)) return false;
        displayed = challenges.deepCopy();
        Set<String> present = new HashSet<>();
        for (JsonElement entry : displayed)
        {
            if (entry.isJsonObject()) present.add(goalKey(entry.getAsJsonObject()));
        }
        expandedGoals.retainAll(present);
        rebuildCards();
        return true;
    }

    void collapseAll()
    {
        if (expandedGoals.isEmpty()) return;
        expandedGoals.clear();
        rebuildCards();
    }

    private static String goalKey(JsonObject goal)
    {
        // Challenge IDs distinguish simultaneous goals for the same skill.
        return text(goal, "id") + ":" + text(goal, "team_id");
    }

    private void rebuildCards()
    {
        removeAll();
        for (JsonElement entry : displayed)
        {
            if (!entry.isJsonObject()) continue;
            add(card(entry.getAsJsonObject()));
            add(Box.createVerticalStrut(6));
        }
        revalidate();
        repaint();
    }

    private JPanel card(JsonObject goal)
    {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBackground(new Color(48, 48, 48));
        card.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        String metric = text(goal, "metric").replace('_', ' ');
        if (!metric.isEmpty()) metric = metric.substring(0, 1).toUpperCase(Locale.ROOT) + metric.substring(1);
        String title = metric.isEmpty() ? "Skilling challenge" : metric;
        String key = goalKey(goal);
        JButton heading = metricHeading(title, text(goal, "metric"));
        card.add(heading);

        JPanel context = new JPanel();
        context.setLayout(new BoxLayout(context, BoxLayout.Y_AXIS));
        context.setOpaque(false);
        context.setAlignmentX(Component.LEFT_ALIGNMENT);
        label(context, text(goal, "window"), MUTED, false);
        label(context, text(goal, "team_name"), MUTED, false);
        Instant end = time(goal, "end_at");
        if (end != null)
            label(context, "Ends " + DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
                .withZone(ZoneId.systemDefault()).format(end), MUTED, false);
        context.add(Box.createVerticalStrut(5));
        card.add(context);

        JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setOpaque(false);
        summary.setAlignmentX(Component.LEFT_ALIGNMENT);
        boolean repeatable = "true".equals(text(goal, "repeatable"));
        label(summary, number(goal, "target_xp") + " XP target", Color.LIGHT_GRAY, true);
        label(summary, number(goal, "points_per_completion") + " pts · " + (repeatable ? "Repeatable" : "Once"), MUTED, false);
        String sync = text(goal, "sync_status");
        boolean available = !"pending".equals(sync) && decimal(goal, "progress_percent") != null;
        if (!available)
        {
            label(summary, "Awaiting WOM data", GOLD, false);
        }
        else
        {
            summary.add(Box.createVerticalStrut(5));
            JProgressBar progress = new JProgressBar(0, 100);
            progress.setValue(progressValue(goal));
            progress.setForeground(GREEN);
            progress.setStringPainted(true);
            progress.setString(progressValue(goal) + "%");
            progress.setAlignmentX(Component.LEFT_ALIGNMENT);
            progress.setPreferredSize(new Dimension(180, 17));
            progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 17));
            summary.add(progress);
            label(summary, number(goal, "progress_xp") + " / " + number(goal, "target_xp") + " XP", Color.LIGHT_GRAY, false);
        }
        JPanel completions = new JPanel(new BorderLayout());
        completions.setOpaque(false);
        completions.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel completionText = new JPanel(new BorderLayout(5, 0));
        completionText.setOpaque(false);
        completionText.add(plainLabel("Completions", MUTED, false), BorderLayout.WEST);
        completionText.add(plainLabel(number(goal, "completions"), Color.LIGHT_GRAY, true), BorderLayout.EAST);
        completions.add(completionText, BorderLayout.EAST);
        completions.setMaximumSize(new Dimension(Integer.MAX_VALUE, completions.getPreferredSize().height));
        summary.add(completions);
        // Keep stale cached progress visibly marked even in the compact view.
        if ("stale".equals(sync)) label(summary, "WOM sync delayed · cached data", GOLD, false);
        card.add(summary);

        JPanel details = new JPanel();
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        details.setAlignmentX(Component.LEFT_ALIGNMENT);
        details.add(Box.createVerticalStrut(5));
        if (available)
        {
            details.add(Box.createVerticalStrut(5));
            row(details, "Team XP", number(goal, "team_xp"), Color.LIGHT_GRAY);
            row(details, "Your XP", number(goal, "personal_xp"), Color.LIGHT_GRAY);
            row(details, "Points earned", number(goal, "points_earned"), GOLD);
            JsonElement top = goal.get("top_contributor");
            if (top != null && top.isJsonObject())
            {
                JsonObject person = top.getAsJsonObject();
                details.add(Box.createVerticalStrut(5));
                label(details, "Top contributor", GOLD, true);
                row(details, text(person, "name"), number(person, "xp") + " XP", Color.LIGHT_GRAY);
            }
            JsonElement contributors = goal.get("contributors");
            if (contributors != null && contributors.isJsonArray() && contributors.getAsJsonArray().size() > 0)
            {
                details.add(Box.createVerticalStrut(5));
                label(details, "Team contributions", MUTED, true);
                for (JsonElement entry : contributors.getAsJsonArray())
                {
                    if (!entry.isJsonObject()) continue;
                    JsonObject person = entry.getAsJsonObject();
                    row(details, text(person, "name"), number(person, "xp") + " XP", Color.LIGHT_GRAY);
                }
            }
        }
        Instant synced = time(goal, "synced_at");
        if (synced != null)
        {
            details.add(Box.createVerticalStrut(5));
            label(details, "WOM synced " + DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
                .withZone(ZoneId.systemDefault()).format(synced), MUTED, false);
        }
        card.add(details);

        Runnable update = () -> {
            boolean expanded = expandedGoals.contains(key);
            context.setVisible(expanded);
            details.setVisible(expanded);
            heading.setText(title + (expanded ? " ▾" : " ▸"));
            heading.setToolTipText(expanded ? "Collapse goal" : "Expand goal");
            // Invisible details must not reserve height in the scrolling list.
            card.invalidate();
            card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
            card.revalidate();
            card.repaint();
        };
        Runnable toggle = () -> {
            if (!expandedGoals.add(key)) expandedGoals.remove(key);
            update.run();
        };
        heading.addActionListener(e -> toggle.run());
        MouseAdapter toggleSummary = new MouseAdapter()
        {
            @Override public void mouseClicked(MouseEvent event)
            {
                if (event.getButton() == MouseEvent.BUTTON1) toggle.run();
            }
        };
        addSummaryClickTargets(summary, toggleSummary);
        update.run();
        return card;
    }

    static Skill skillForMetric(String metric)
    {
        if (metric == null) return null;
        String name = metric.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        switch (name)
        {
            case "RUNECRAFTING": name = "RUNECRAFT"; break;
            case "DEFENSE": name = "DEFENCE"; break;
            case "HIT_POINTS": name = "HITPOINTS"; break;
            case "OVERALL": return null;
            default: break;
        }
        try { return Skill.valueOf(name); }
        catch (IllegalArgumentException ex) { return null; }
    }

    private JButton metricHeading(String title, String metric)
    {
        JButton heading = new JButton();
        heading.putClientProperty("html.disable", Boolean.TRUE);
        heading.setText(title);
        heading.setForeground(GOLD);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        heading.setHorizontalAlignment(JButton.LEFT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setContentAreaFilled(false);
        heading.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        heading.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Skill skill = skillForMetric(metric);
        if (skill != null && skillIcons != null)
        {
            try
            {
                BufferedImage icon = skillIcons.getSkillImage(skill, true);
                if (icon != null)
                {
                    heading.setIcon(new ImageIcon(icon));
                    heading.setIconTextGap(5);
                }
            }
            catch (RuntimeException ignored)
            {
                // An unavailable client resource must not hide the metric.
            }
        }
        heading.setMaximumSize(new Dimension(Integer.MAX_VALUE, heading.getPreferredSize().height));
        return heading;
    }

    private static void addSummaryClickTargets(Component component, MouseAdapter listener)
    {
        component.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        component.addMouseListener(listener);
        if (component instanceof Container)
        {
            for (Component child : ((Container) component).getComponents())
                addSummaryClickTargets(child, listener);
        }
    }

    private static JLabel plainLabel(String text, Color color, boolean bold)
    {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(text);
        // Tooltip is escaped because Swing may interpret HTML-looking strings.
        label.setToolTipText("<html>" + text.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;") + "</html>");
        label.setForeground(color);
        if (bold) label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        return label;
    }

    private static void label(JPanel parent, String text, Color color, boolean bold)
    {
        if (text.isEmpty()) return;
        // BorderLayout allows long labels to shrink with the sidebar rather than widen it.
        JPanel line = new JPanel(new BorderLayout());
        line.setOpaque(false);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        line.add(plainLabel(text, color, bold), BorderLayout.CENTER);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, line.getPreferredSize().height));
        parent.add(line);
    }

    private static void row(JPanel parent, String name, String value, Color color)
    {
        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(plainLabel(name, MUTED, false), BorderLayout.CENTER);
        row.add(plainLabel(value, color, true), BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        parent.add(row);
    }

    static int progressValue(JsonObject goal)
    {
        BigDecimal value = decimal(goal, "progress_percent");
        return value == null ? 0 : value.max(BigDecimal.ZERO).min(BigDecimal.valueOf(100)).intValue();
    }

    static String number(JsonObject goal, String key)
    {
        BigDecimal value = decimal(goal, key);
        if (value == null) return "—";
        NumberFormat format = NumberFormat.getNumberInstance(Locale.UK);
        format.setMaximumFractionDigits(2);
        return format.format(value);
    }

    private static BigDecimal decimal(JsonObject goal, String key)
    {
        try { return new BigDecimal(text(goal, key)); }
        catch (NumberFormatException e) { return null; }
    }

    private static String text(JsonObject object, String key)
    {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    private static Instant time(JsonObject goal, String key)
    {
        try { return OffsetDateTime.parse(text(goal, key)).toInstant(); }
        catch (RuntimeException e) { return null; }
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(215, getPreferredSize().height); }
    @Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 16; }
    @Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return Math.max(16, visible.height - 16); }
    @Override public boolean getScrollableTracksViewportWidth() { return true; }
    @Override public boolean getScrollableTracksViewportHeight() { return false; }
}
