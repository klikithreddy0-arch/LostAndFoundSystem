// LostAndFoundApp.java
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.stream.Collectors;

/*
Final Lost & Found app - single file
- Persistent storage in text files (users.txt, items.txt)
- Verification: compare name + color + size + unique feature (need >=2 matches)
- Claim attempts limited to 3 (admin override required afterwards)
- Privacy: lists hide color/size/unique/phone; owner/admin/revealed can view details
- My Items shows full details for item owner
*/

public class LostAndFoundApp extends JFrame {
    // ---------- Files ----------
    private static final String USERS_FILE = "users.txt";   // username|password|phone|isAdmin
    private static final String ITEMS_FILE = "items.txt";   // id|title|place|status|owner|ownerPhone|createdAt|revealed|claimAttempts|color|size|uniqueFeature
    private static final String LOG_FILE = "activity.log";
    private final Object FILE_LOCK = new Object();

    // ---------- Domain classes ----------
    static class User {
        String username;
        String password;
        String phone;
        boolean admin;
        User(String u, String p, String ph, boolean a) { username=u; password=p; phone=ph; admin=a; }
    }

    static class Item {
        int id;
        String title;
        String place;
        String status; // LOST, FOUND, RETURNED
        String owner;
        String ownerPhone;
        String createdAt;
        boolean revealed;
        int claimAttempts;
        String color;
        String size;
        String uniqueFeature;

        Item(int id, String title, String place, String status, String owner, String ownerPhone,
             boolean revealed, int claimAttempts, String color, String size, String uniqueFeature, String createdAt) {
            this.id = id; this.title = title; this.place = place; this.status = status;
            this.owner = owner; this.ownerPhone = ownerPhone; this.revealed = revealed;
            this.claimAttempts = claimAttempts; this.color = color; this.size = size;
            this.uniqueFeature = uniqueFeature;
            this.createdAt = createdAt == null ? new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) : createdAt;
        }
    }

    // ---------- In-memory storage ----------
    private final List<User> users = Collections.synchronizedList(new ArrayList<>());
    private final List<Item> items = Collections.synchronizedList(new ArrayList<>());
    private User currentUser = null;
    private int nextId = 1;

    // ---------- UI components ----------
    private final CardLayout mainCard = new CardLayout();
    private final JPanel mainPanel = new JPanel(mainCard);

    private JPanel listCardPanel; // CardLayout panel contains 3 JLists
    private DefaultListModel<Item> lostModel = new DefaultListModel<>();
    private DefaultListModel<Item> foundModel = new DefaultListModel<>();
    private DefaultListModel<Item> returnedModel = new DefaultListModel<>();
    private JList<Item> lostList, foundList, returnedList;

    private JTextArea detailArea;
    private JButton btnEdit, btnDelete, btnClaim;

    // Colors and sizes arrays
    private final String[] COLORS = {
            "Black","Blue","Red","White","Grey","Green","Yellow","Pink","Brown","Purple","Orange","Other"
    };
    private final String[] SIZES = {
            "Tiny","Very Small","Small","Medium","Large","Very Large","Huge","Other"
    };

    public LostAndFoundApp() {
        super("Lost & Found System");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1000, 640);
        setLocationRelativeTo(null);

        // load data
        loadAll();
        // ensure admin exists (only if none)
        ensureAdminExists();

        buildUI();
        refreshModels();
    }

    // ---------- Persistent storage helpers ----------
    private void appendLog(String msg) {
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " - " + msg;
        try (PrintWriter pw = new PrintWriter(new FileWriter(LOG_FILE, true))) { pw.println(line); }
        catch (IOException ignored) {}
    }

    // Save users to USERS_FILE (atomic)
    private void saveUsers() {
        synchronized (FILE_LOCK) {
            File tmp = new File(USERS_FILE + ".tmp");
            try (PrintWriter pw = new PrintWriter(new FileWriter(tmp))) {
                synchronized (users) {
                    for (User u : users) {
                        pw.println(escape(u.username) + "|" + escape(u.password) + "|" + escape(u.phone) + "|" + (u.admin ? "1" : "0"));
                    }
                }
                pw.flush();
                Files.move(tmp.toPath(), Paths.get(USERS_FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                appendLog("Failed saving users: " + e.getMessage());
            } finally {
                if (tmp.exists()) tmp.delete();
            }
        }
    }

    // Save items to ITEMS_FILE (atomic)
    private void saveItems() {
        synchronized (FILE_LOCK) {
            File tmp = new File(ITEMS_FILE + ".tmp");
            try (PrintWriter pw = new PrintWriter(new FileWriter(tmp))) {
                synchronized (items) {
                    for (Item it : items) {
                        // id|title|place|status|owner|ownerPhone|createdAt|revealed|claimAttempts|color|size|uniqueFeature
                        pw.println(it.id + "|" + escape(it.title) + "|" + escape(it.place) + "|" + escape(it.status) + "|"
                                + escape(it.owner) + "|" + escape(it.ownerPhone) + "|" + escape(it.createdAt) + "|"
                                + (it.revealed ? "1" : "0") + "|" + it.claimAttempts + "|" + escape(it.color) + "|" + escape(it.size) + "|" + escape(it.uniqueFeature));
                    }
                }
                pw.flush();
                Files.move(tmp.toPath(), Paths.get(ITEMS_FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                appendLog("Failed saving items: " + e.getMessage());
            } finally {
                if (tmp.exists()) tmp.delete();
            }
        }
    }

    private void saveAll() {
        saveUsers();
        saveItems();
        appendLog("Saved all data");
    }

    private void loadAll() {
        synchronized (FILE_LOCK) {
            users.clear(); items.clear();
            // load users
            File uf = new File(USERS_FILE);
            if (uf.exists()) {
                try (Scanner sc = new Scanner(uf)) {
                    while (sc.hasNextLine()) {
                        String line = sc.nextLine();
                        String[] parts = splitEscaped(line, '|', 4);
                        if (parts.length >= 4) {
                            String u = unescape(parts[0]);
                            String p = unescape(parts[1]);
                            String ph = unescape(parts[2]);
                            boolean adm = "1".equals(parts[3]);
                            users.add(new User(u, p, ph, adm));
                        }
                    }
                } catch (Exception e) { appendLog("Load users error: " + e.getMessage()); }
            }

            // load items
            File itf = new File(ITEMS_FILE);
            if (itf.exists()) {
                try (Scanner sc = new Scanner(itf)) {
                    while (sc.hasNextLine()) {
                        String line = sc.nextLine();
                        String[] parts = splitEscaped(line, '|', 12);
                        if (parts.length >= 12) {
                            int id = Integer.parseInt(parts[0]);
                            String title = unescape(parts[1]);
                            String place = unescape(parts[2]);
                            String status = unescape(parts[3]);
                            String owner = unescape(parts[4]);
                            String ownerPhone = unescape(parts[5]);
                            String createdAt = unescape(parts[6]);
                            boolean revealed = "1".equals(parts[7]);
                            int attempts = Integer.parseInt(parts[8]);
                            String color = unescape(parts[9]);
                            String size = unescape(parts[10]);
                            String unique = unescape(parts[11]);
                            items.add(new Item(id, title, place, status, owner, ownerPhone, revealed, attempts, color, size, unique, createdAt));
                            if (id >= nextId) nextId = id + 1;
                        }
                    }
                } catch (Exception e) { appendLog("Load items error: " + e.getMessage()); }
            }
        }
    }

    // escaping utility: replaces '|' and newline and backslash
    private String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("|", "\\|").replace("\n", "\\n");
    }
    private String unescape(String s) {
        if (s == null) return "";
        // process backslash escapes
        StringBuilder sb = new StringBuilder();
        boolean esc = false;
        for (int i=0;i<s.length();++i) {
            char c = s.charAt(i);
            if (esc) {
                if (c == 'n') sb.append('\n');
                else sb.append(c);
                esc = false;
            } else {
                if (c == '\\') esc = true; else sb.append(c);
            }
        }
        return sb.toString();
    }

    // Split but respect escaped separators
    private String[] splitEscaped(String line, char sep, int maxParts) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean esc = false;
        int count = 0;
        for (int i=0;i<line.length();++i) {
            char c = line.charAt(i);
            if (esc) { cur.append(c); esc = false; continue; }
            if (c == '\\') { esc = true; continue; }
            if (c == sep && (maxParts <= 0 || count < maxParts-1)) {
                parts.add(cur.toString()); cur.setLength(0); count++; continue;
            }
            cur.append(c);
        }
        parts.add(cur.toString());
        return parts.toArray(new String[0]);
    }

    // ---------- Admin existence ----------
    private void ensureAdminExists() {
        synchronized (users) {
            boolean any = users.stream().anyMatch(u -> u.admin);
            if (!any) {
                // create default admin only once
                users.add(new User("admin", "admin", "0000000000", true));
                saveUsers();
                appendLog("Default admin created");
            }
        }
    }

    // ---------- UI building ----------
    private void buildUI() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(new EmptyBorder(6,6,6,6));

        // Sidebar
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(new EmptyBorder(10,10,10,10));
        side.setBackground(new Color(245,245,245));
        JLabel title = new JLabel("Lost & Found");
        title.setFont(new Font("SansSerif", Font.BOLD, 18));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        side.add(title);
        side.add(Box.createRigidArea(new Dimension(0,8)));

        JButton btnHome = new JButton("Home");
        JButton btnLost = new JButton("Lost Items");
        JButton btnFound = new JButton("Found Items");
        JButton btnReturned = new JButton("Returned");
        JButton btnReport = new JButton("Report Item");
        JButton btnMy = new JButton("My Items");
        JButton btnAdmin = new JButton("Admin Panel");
        JButton btnLogin = new JButton("Login/Register");
        JButton btnLogout = new JButton("Logout");

        List<JButton> arr = Arrays.asList(btnHome, btnLost, btnFound, btnReturned, btnReport, btnMy, btnAdmin, btnLogin, btnLogout);
        for (JButton b : arr) {
            b.setMaximumSize(new Dimension(220, 36));
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setFocusPainted(false);
            side.add(b);
            side.add(Box.createRigidArea(new Dimension(0,6)));
        }

        root.add(side, BorderLayout.WEST);

        // Main panel cards
        mainPanel.add(buildHomePanel(), "HOME");
        mainPanel.add(buildListsPanel(), "LISTS");
        mainPanel.add(buildReportPanel(), "REPORT");
        mainPanel.add(buildAdminPanel(), "ADMIN");
        mainPanel.add(buildMyItemsPanel(), "MYITEMS");

        root.add(mainPanel, BorderLayout.CENTER);

        setContentPane(root);

        // Button actions
        btnHome.addActionListener(e -> mainCard.show(mainPanel, "HOME"));

        btnLost.addActionListener(e -> {
            refreshModels();
            CardLayout cl = (CardLayout) listCardPanel.getLayout();
            cl.show(listCardPanel, "LOST");
            mainCard.show(mainPanel, "LISTS");
        });

        btnFound.addActionListener(e -> {
            refreshModels();
            CardLayout cl = (CardLayout) listCardPanel.getLayout();
            cl.show(listCardPanel, "FOUND");
            mainCard.show(mainPanel, "LISTS");
        });

        btnReturned.addActionListener(e -> {
            refreshModels();
            CardLayout cl = (CardLayout) listCardPanel.getLayout();
            cl.show(listCardPanel, "RETURNED");
            mainCard.show(mainPanel, "LISTS");
        });

        btnReport.addActionListener(e -> {
            if (!ensureLoggedIn()) return;
            mainCard.show(mainPanel, "REPORT");
        });

        btnMy.addActionListener(e -> {
            if (!ensureLoggedIn()) return;
            refreshModels();
            populateMyItemsPanel(); // populate when requested
            mainCard.show(mainPanel, "MYITEMS");
        });

        btnAdmin.addActionListener(e -> {
            if (!ensureLoggedIn()) return;
            if (currentUser.admin) {
                // reveal everything to admin
                synchronized (items) { for (Item it : items) it.revealed = true; }
                saveItems();
                refreshModels();
                mainCard.show(mainPanel, "ADMIN");
            } else {
                JOptionPane.showMessageDialog(this, "Admin access only.");
            }
        });

        btnLogin.addActionListener(e -> showLoginDialog());
        btnLogout.addActionListener(e -> {
            currentUser = null;
            JOptionPane.showMessageDialog(this, "Logged out.");
            mainCard.show(mainPanel, "HOME");
            refreshModels();
        });

        mainCard.show(mainPanel, "HOME");
    }

    private JPanel buildHomePanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(new EmptyBorder(12,12,12,12));
        JLabel h = new JLabel("Welcome to the Lost & Found System");
        h.setFont(new Font("SansSerif", Font.BOLD, 20));
        p.add(h, BorderLayout.NORTH);
        JTextArea info = new JTextArea(
                "Instructions:\n" +
                "- Login/Register to report items or claim found items.\n" +
                "- Report form includes color, size and unique feature.\n" +
                "- Admin account is created automatically once (admin/admin).\n");
        info.setEditable(false); info.setLineWrap(true); info.setWrapStyleWord(true);
        info.setBackground(p.getBackground());
        p.add(info, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildListsPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(new EmptyBorder(8,8,8,8));

        lostList = new JList<>(lostModel);
        foundList = new JList<>(foundModel);
        returnedList = new JList<>(returnedModel);

        ShortRenderer renderer = new ShortRenderer();
        lostList.setCellRenderer(renderer);
        foundList.setCellRenderer(renderer);
        returnedList.setCellRenderer(renderer);

        listCardPanel = new JPanel(new CardLayout());
        listCardPanel.add(new JScrollPane(lostList), "LOST");
        listCardPanel.add(new JScrollPane(foundList), "FOUND");
        listCardPanel.add(new JScrollPane(returnedList), "RETURNED");

        p.add(listCardPanel, BorderLayout.CENTER);

        // details panel
        JPanel right = new JPanel(new BorderLayout(8,8));
        detailArea = new JTextArea();
        detailArea.setEditable(false); detailArea.setLineWrap(true); detailArea.setWrapStyleWord(true);
        right.add(new JScrollPane(detailArea), BorderLayout.CENTER);

        JPanel actions = new JPanel(new GridLayout(4,1,6,6));
        btnEdit = new JButton("Edit");
        btnDelete = new JButton("Delete");
        btnClaim = new JButton("Claim (FOUND)");
        JButton btnRefresh = new JButton("Refresh");
        actions.add(btnEdit); actions.add(btnDelete); actions.add(btnClaim); actions.add(btnRefresh);

        btnEdit.setEnabled(false); btnDelete.setEnabled(false); btnClaim.setEnabled(false);
        right.add(actions, BorderLayout.SOUTH);
        p.add(right, BorderLayout.EAST);

        // selection listener for all lists
        ListSelectionListener sel = e -> {
            if (e.getValueIsAdjusting()) return;
            Item it = getSelectedItem();
            showDetailsFor(it);
        };
        lostList.addListSelectionListener(sel);
        foundList.addListSelectionListener(sel);
        returnedList.addListSelectionListener(sel);

        btnEdit.addActionListener(e -> editSelected());
        btnDelete.addActionListener(e -> deleteSelected());
        btnClaim.addActionListener(e -> claimSelected());
        btnRefresh.addActionListener(e -> refreshModels());

        return p;
    }

    private JPanel buildReportPanel() {
        JPanel p = new JPanel(new BorderLayout(10,10));
        p.setBorder(new EmptyBorder(12,12,12,12));
        JPanel form = new JPanel(new GridLayout(0,2,8,8));

        JTextField tfTitle = new JTextField();
        JTextField tfPlace = new JTextField();
        JComboBox<String> cbColor = new JComboBox<>(COLORS);
        JComboBox<String> cbSize = new JComboBox<>(SIZES);
        JTextField tfColorOther = new JTextField();
        JTextField tfSizeOther = new JTextField();
        JTextField tfUnique = new JTextField();
        JComboBox<String> cbStatus = new JComboBox<>(new String[]{"LOST","FOUND"});

        // By default hide "Other" textfields
        tfColorOther.setEnabled(false);
        tfSizeOther.setEnabled(false);

        // show/hide "Other" for color
        cbColor.addActionListener(e -> {
            String sel = (String) cbColor.getSelectedItem();
            tfColorOther.setEnabled("Other".equalsIgnoreCase(sel));
            if (!tfColorOther.isEnabled()) tfColorOther.setText("");
        });

        // show/hide "Other" for size
        cbSize.addActionListener(e -> {
            String sel = (String) cbSize.getSelectedItem();
            tfSizeOther.setEnabled("Other".equalsIgnoreCase(sel));
            if (!tfSizeOther.isEnabled()) tfSizeOther.setText("");
        });

        form.add(new JLabel("Title:")); form.add(tfTitle);
        form.add(new JLabel("Place:")); form.add(tfPlace);
        form.add(new JLabel("Status:")); form.add(cbStatus);
        form.add(new JLabel("Color:")); form.add(cbColor);
        form.add(new JLabel("Color (if Other):")); form.add(tfColorOther);
        form.add(new JLabel("Size:")); form.add(cbSize);
        form.add(new JLabel("Size (if Other):")); form.add(tfSizeOther);
        form.add(new JLabel("Unique feature:")); form.add(tfUnique);

        p.add(form, BorderLayout.CENTER);

        JPanel bottom = new JPanel();
        JButton btnSubmit = new JButton("Submit Report");
        JButton btnClear = new JButton("Clear");
        bottom.add(btnSubmit);
        bottom.add(btnClear);
        p.add(bottom, BorderLayout.SOUTH);

        // Clear action
        btnClear.addActionListener(e -> {
            tfTitle.setText("");
            tfPlace.setText("");
            tfUnique.setText("");
            cbColor.setSelectedIndex(0);
            cbSize.setSelectedIndex(0);
            tfColorOther.setText(""); tfColorOther.setEnabled(false);
            tfSizeOther.setText(""); tfSizeOther.setEnabled(false);
            cbStatus.setSelectedIndex(0);
        });

        // Submit action
        btnSubmit.addActionListener(e -> {
            if (!ensureLoggedIn()) return;
            String title = tfTitle.getText().trim();
            String place = tfPlace.getText().trim();
            String status = (String) cbStatus.getSelectedItem();
            String color = (String) cbColor.getSelectedItem();
            if ("Other".equalsIgnoreCase(color)) color = tfColorOther.getText().trim();
            String size = (String) cbSize.getSelectedItem();
            if ("Other".equalsIgnoreCase(size)) size = tfSizeOther.getText().trim();
            String unique = tfUnique.getText().trim();

            if (title.isEmpty() || unique.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Please provide at least Title and Unique feature.");
                return;
            }
            if (color == null) color = "";
            if (size == null) size = "";

            Item it = new Item(nextId++, title, place, status, currentUser.username, currentUser.phone,
                    false, 0, color, size, unique, null);
            synchronized (items) { items.add(it); }
            saveItems();
            refreshModels();
            appendLog("Item reported: " + it.id + " by " + currentUser.username);
            JOptionPane.showMessageDialog(this, "Item reported successfully.");

            // auto clear
            btnClear.doClick();
            // show relevant list
            CardLayout cl = (CardLayout) listCardPanel.getLayout();
            cl.show(listCardPanel, status);
            mainCard.show(mainPanel, "LISTS");
        });

        return p;
    }

    private JPanel buildAdminPanel() {
        JPanel p = new JPanel(new BorderLayout(8,8));
        p.setBorder(new EmptyBorder(8,8,8,8));

        // items view (table-like) and user list
        DefaultListModel<Item> itemsModel = new DefaultListModel<>();
        JList<Item> itemsList = new JList<>(itemsModel);
        itemsList.setCellRenderer(new ShortRendererDetailed(true)); // detailed for admin
        synchronized (items) { items.forEach(itemsModel::addElement); }

        DefaultListModel<User> usersModel = new DefaultListModel<>();
        JList<User> usersList = new JList<>(usersModel);
        usersList.setCellRenderer((list, value, index, isSel, hasFocus) -> {
            JLabel l = new JLabel(value.username + " (" + value.phone + (value.admin ? ", admin" : "") + ")");
            if (isSel) l.setOpaque(true);
            return l;
        });
        synchronized (users) { users.forEach(usersModel::addElement); }

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(itemsList), new JScrollPane(usersList));
        split.setResizeWeight(0.7);
        p.add(split, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new GridLayout(1,4,6,6));
        JButton btnReveal = new JButton("Reveal Phone (selected item)");
        JButton btnRemoveItem = new JButton("Remove Item");
        JButton btnResetAttempts = new JButton("Reset Attempts");
        JButton btnRemoveUser = new JButton("Remove User");
        bottom.add(btnReveal); bottom.add(btnRemoveItem); bottom.add(btnResetAttempts); bottom.add(btnRemoveUser);
        p.add(bottom, BorderLayout.SOUTH);

        // refresh action for admin panel components
        Runnable refreshAdmin = () -> {
            itemsModel.clear(); usersModel.clear();
            synchronized (items) { items.stream().sorted(Comparator.comparingInt(x -> x.id)).forEach(itemsModel::addElement); }
            synchronized (users) { users.forEach(usersModel::addElement); }
        };

        btnReveal.addActionListener(e -> {
            Item it = itemsList.getSelectedValue();
            if (it == null) return;
            it.revealed = true;
            saveItems();
            appendLog("Admin revealed phone for item " + it.id);
            refreshAdmin.run();
        });

        btnRemoveItem.addActionListener(e -> {
            Item it = itemsList.getSelectedValue();
            if (it == null) return;
            int r = JOptionPane.showConfirmDialog(this, "Remove item " + it.id + "?", "Confirm", JOptionPane.YES_NO_OPTION);
            if (r == JOptionPane.YES_OPTION) {
                synchronized (items) { items.removeIf(x -> x.id == it.id); }
                saveItems();
                appendLog("Admin removed item " + it.id);
                refreshAdmin.run();
            }
        });

        btnResetAttempts.addActionListener(e -> {
            Item it = itemsList.getSelectedValue();
            if (it == null) return;
            it.claimAttempts = 0;
            saveItems();
            appendLog("Admin reset attempts for item " + it.id);
            refreshAdmin.run();
        });

        btnRemoveUser.addActionListener(e -> {
            User u = usersList.getSelectedValue();
            if (u == null) return;
            if (u.username.equals(currentUser.username)) { JOptionPane.showMessageDialog(this, "Cannot remove yourself."); return; }
            int r = JOptionPane.showConfirmDialog(this, "Remove user " + u.username + "?", "Confirm", JOptionPane.YES_NO_OPTION);
            if (r == JOptionPane.YES_OPTION) {
                synchronized (users) { users.removeIf(x -> x.username.equals(u.username)); }
                saveUsers();
                appendLog("Admin removed user " + u.username);
                refreshAdmin.run();
            }
        });

        return p;
    }

    private JTextArea myItemsPanelTextArea;
    private void populateMyItemsPanel() {
        if (myItemsPanelTextArea == null) return;
        StringBuilder sb = new StringBuilder();
        if (currentUser == null) {
            sb.append("Login to see your items.");
        } else {
            synchronized (items) {
                items.stream().filter(it -> currentUser.username.equals(it.owner))
                        .sorted(Comparator.comparingInt(it -> it.id))
                        .forEach(it -> sb.append(formatItemLong(it)).append("\n\n"));
            }
        }
        myItemsPanelTextArea.setText(sb.toString());
    }

    private JPanel buildMyItemsPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(new EmptyBorder(8,8,8,8));
        JTextArea txt = new JTextArea();
        myItemsPanelTextArea = txt;
        txt.setEditable(false);
        txt.setLineWrap(true); txt.setWrapStyleWord(true); 
        myItemsPanelTextArea = txt;// keep reference
        // We'll return an actual panel containing txt and keep txt reference accessible
        p.add(new JScrollPane(txt), BorderLayout.CENTER);

        JButton btnBack = new JButton("Back to lists");
        p.add(btnBack, BorderLayout.SOUTH);
        btnBack.addActionListener(e -> {
            refreshModels();
            mainCard.show(mainPanel, "LISTS");
        });

        // store reference to text area for population
        myItemsPanelTextArea = txt;

        return p;
    }

    // ---------- Helpers for list/details ----------
    private Item getSelectedItem() {
        if (lostList != null && lostList.isShowing() && !lostList.isSelectionEmpty()) return lostList.getSelectedValue();
        if (foundList != null && foundList.isShowing() && !foundList.isSelectionEmpty()) return foundList.getSelectedValue();
        if (returnedList != null && returnedList.isShowing() && !returnedList.isSelectionEmpty()) return returnedList.getSelectedValue();
        // fallback: whichever has selection
        if (lostList != null && !lostList.isSelectionEmpty()) return lostList.getSelectedValue();
        if (foundList != null && !foundList.isSelectionEmpty()) return foundList.getSelectedValue();
        if (returnedList != null && !returnedList.isSelectionEmpty()) return returnedList.getSelectedValue();
        return null;
    }

    // showDetailsFor now hides sensitive details unless owner/admin/revealed
    private void showDetailsFor(Item it) {
        if (it == null) {
            detailArea.setText("");
            btnEdit.setEnabled(false); btnDelete.setEnabled(false); btnClaim.setEnabled(false);
            return;
        }
        // Basic visible info
        StringBuilder sb = new StringBuilder();
        sb.append("ID: ").append(it.id).append("\n");
        sb.append("Title: ").append(it.title).append("\n");
        sb.append("Status: ").append(it.status).append("\n");
        //sb.append("Place: ").append(it.place).append("\n");
        sb.append("Created: ").append(it.createdAt).append("\n");

        boolean ownerAccess = (currentUser != null && currentUser.username.equals(it.owner));
        boolean adminAccess = (currentUser != null && currentUser.admin);
        boolean visible = ownerAccess || adminAccess || it.revealed;

        if (visible) {
            sb.append("Color: ").append(it.color).append("\n");
            sb.append("Size: ").append(it.size).append("\n");
            sb.append("Unique feature: ").append(it.uniqueFeature).append("\n");
            sb.append("Owner: ").append(it.owner == null ? "—" : it.owner).append("\n");
            sb.append("Phone: ").append(it.ownerPhone).append("\n");
            sb.append("Claim attempts: ").append(it.claimAttempts).append("\n");
        } else {
            sb.append("\n--- Sensitive details hidden for privacy ---\n");
            sb.append("Only the item owner, admin, or after successful verification can view full details.\n");
        }

        detailArea.setText(sb.toString());

        boolean ownerOrAdmin = currentUser != null && (currentUser.admin || currentUser.username.equals(it.owner));
        btnEdit.setEnabled(ownerOrAdmin);
        btnDelete.setEnabled(ownerOrAdmin);
        btnClaim.setEnabled("FOUND".equals(it.status) && currentUser != null && it.claimAttempts < 3);
    }

    private String formatItemLong(Item it) {
        StringBuilder sb = new StringBuilder();
        sb.append("ID: ").append(it.id).append("\n");
        sb.append("Title: ").append(it.title).append("\n");
        sb.append("Status: ").append(it.status).append("\n");
        sb.append("Place: ").append(it.place).append("\n");
        sb.append("Color: ").append(it.color).append("\n");
        sb.append("Size: ").append(it.size).append("\n");
        sb.append("Unique: ").append(it.uniqueFeature).append("\n");
        sb.append("Created: ").append(it.createdAt).append("\n");
        sb.append("Owner: ").append(it.owner == null ? "—" : it.owner).append("\n");
        sb.append("Phone: ").append(it.ownerPhone).append("\n");
        sb.append("Claim attempts: ").append(it.claimAttempts).append("\n");
        return sb.toString();
    }

    private String formatItemShort(Item it) {
        return it.id + ": " + it.title + " (" + it.place + ") [" + it.status + "]";
    }

    private void refreshModels() {
        SwingUtilities.invokeLater(() -> {
            lostModel.clear(); foundModel.clear(); returnedModel.clear();
            synchronized (items) {
                items.stream().sorted(Comparator.comparingInt(it -> it.id)).forEach(it -> {
                    switch (it.status) {
                        case "LOST": lostModel.addElement(it); break;
                        case "FOUND": foundModel.addElement(it); break;
                        case "RETURNED": returnedModel.addElement(it); break;
                        default: foundModel.addElement(it); break;
                    }
                });
            }
            detailArea.setText("");
            btnEdit.setEnabled(false); btnDelete.setEnabled(false); btnClaim.setEnabled(false);
        });
    }

    // ---------- Edit / Delete / Claim ----------
    private void editSelected() {
        Item it = getSelectedItem();
        if (it == null) return;
        if (currentUser == null || !(currentUser.admin || currentUser.username.equals(it.owner))) {
            JOptionPane.showMessageDialog(this, "Not allowed to edit.");
            return;
        }
        JPanel panel = new JPanel(new GridLayout(0,1,6,6));
        JTextField tfTitle = new JTextField(it.title);
        JTextField tfPlace = new JTextField(it.place);
        JComboBox<String> cbStatus = new JComboBox<>(new String[]{"LOST","FOUND","RETURNED"});
        cbStatus.setSelectedItem(it.status);
        JComboBox<String> cbColor = new JComboBox<>(COLORS);
        cbColor.setEditable(true); cbColor.setSelectedItem(it.color == null ? COLORS[0] : it.color);
        JComboBox<String> cbSize = new JComboBox<>(SIZES);
        cbSize.setEditable(true); cbSize.setSelectedItem(it.size == null ? SIZES[2] : it.size);
        JTextField tfUnique = new JTextField(it.uniqueFeature);

        panel.add(new JLabel("Title:")); panel.add(tfTitle);
        panel.add(new JLabel("Place:")); panel.add(tfPlace);
        panel.add(new JLabel("Status:")); panel.add(cbStatus);
        panel.add(new JLabel("Color:")); panel.add(cbColor);
        panel.add(new JLabel("Size:")); panel.add(cbSize);
        panel.add(new JLabel("Unique:")); panel.add(tfUnique);

        int r = JOptionPane.showConfirmDialog(this, panel, "Edit Item", JOptionPane.OK_CANCEL_OPTION);
        if (r == JOptionPane.OK_OPTION) {
            it.title = tfTitle.getText().trim();
            it.place = tfPlace.getText().trim();
            it.status = (String) cbStatus.getSelectedItem();
            it.color = cbColor.getSelectedItem() == null ? "" : cbColor.getSelectedItem().toString();
            it.size = cbSize.getSelectedItem() == null ? "" : cbSize.getSelectedItem().toString();
            it.uniqueFeature = tfUnique.getText().trim();
            saveItems();
            refreshModels();
            appendLog("Item edited: " + it.id + " by " + currentUser.username);
        }
    }

    private void deleteSelected() {
        Item it = getSelectedItem();
        if (it == null) return;
        if (currentUser == null || !(currentUser.admin || currentUser.username.equals(it.owner))) {
            JOptionPane.showMessageDialog(this, "Not allowed to delete.");
            return;
        }
        int r = JOptionPane.showConfirmDialog(this, "Delete item " + it.id + "?", "Confirm", JOptionPane.YES_NO_OPTION);
        if (r == JOptionPane.YES_OPTION) {
            synchronized (items) { items.removeIf(x -> x.id == it.id); }
            saveItems();
            refreshModels();
            appendLog("Item deleted: " + it.id + " by " + currentUser.username);
        }
    }

    private void claimSelected() {
        Item it = getSelectedItem();
        if (it == null) return;
        if (!"FOUND".equals(it.status)) { JOptionPane.showMessageDialog(this, "Only FOUND items can be claimed."); return; }
        if (currentUser == null) { JOptionPane.showMessageDialog(this, "Login to claim."); return; }

        // check attempts limit
        if (it.claimAttempts >= 3) {
            JOptionPane.showMessageDialog(this, "This item has reached maximum failed attempts (3). Admin review required.");
            return;
        }

        // if claimant is the owner, immediate return
        if (currentUser.username.equals(it.owner)) {
            it.status = "RETURNED";
            it.revealed = true;
            saveItems();
            refreshModels();
            JOptionPane.showMessageDialog(this, "Marked as returned to you.");
            appendLog("Owner reclaimed item " + it.id);
            return;
        }

        // Ask for verification fields (NO phone)
        JPanel panel = new JPanel(new GridLayout(0,1,6,6));
        JTextField tfName = new JTextField();
        JTextField tfColor = new JTextField();
        JTextField tfSize = new JTextField();
        JTextField tfUnique = new JTextField();
        panel.add(new JLabel("Enter item name/title:")); panel.add(tfName);
        panel.add(new JLabel("Enter color:")); panel.add(tfColor);
        panel.add(new JLabel("Enter size:")); panel.add(tfSize);
        panel.add(new JLabel("Enter unique feature:")); panel.add(tfUnique);

        int r = JOptionPane.showConfirmDialog(this, panel, "Verification (enter details)", JOptionPane.OK_CANCEL_OPTION);
        if (r != JOptionPane.OK_OPTION) return;

        String inName = tfName.getText().trim();
        String inColor = tfColor.getText().trim();
        String inSize = tfSize.getText().trim();
        String inUnique = tfUnique.getText().trim();

        // compute matches based on B: name + color + size + unique
        int score = 0;
        if (!inName.isEmpty() && inName.equalsIgnoreCase(it.title)) score++;
        if (!inColor.isEmpty() && inColor.equalsIgnoreCase(it.color)) score++;
        if (!inSize.isEmpty() && inSize.equalsIgnoreCase(it.size)) score++;
        if (!inUnique.isEmpty() && inUnique.equalsIgnoreCase(it.uniqueFeature)) score++;

        if (score >= 2) { // success when >= 2 matches
            it.revealed = true;
            it.status = "RETURNED";
            saveItems();
            refreshModels();
            JOptionPane.showMessageDialog(this, "Verification successful! Item returned.");
            appendLog("Item claimed successfully: " + it.id + " by " + currentUser.username + " (score=" + score + ")");
        } else {
            it.claimAttempts++;
            saveItems();
            refreshModels();
            int left = Math.max(0, 3 - it.claimAttempts);
            JOptionPane.showMessageDialog(this, "Verification failed. Matches: " + score + ". Attempts left: " + left);
            appendLog("Failed claim attempt for item " + it.id + " by " + currentUser.username + " (score=" + score + ")");
            if (it.claimAttempts >= 3) {
                JOptionPane.showMessageDialog(this, "Maximum failed attempts reached. Admin review required.");
            }
        }
    }

    // ---------- Login/Register ----------
    private boolean ensureLoggedIn() {
        if (currentUser != null) return true;
        showLoginDialog();
        return currentUser != null;
    }

    private void showLoginDialog() {
        JDialog dialog = new JDialog(this, "Login / Register", true);
        dialog.setSize(420, 320);
        dialog.setLocationRelativeTo(this);
        JPanel panel = new JPanel(new BorderLayout(8,8));
        panel.setBorder(new EmptyBorder(8,8,8,8));

        JPanel fields = new JPanel(new GridLayout(0,1,6,6));
        JTextField tfUser = new JTextField();
        JPasswordField pfPass = new JPasswordField();
        JTextField tfPhone = new JTextField();
        fields.add(new JLabel("Username:")); fields.add(tfUser);
        fields.add(new JLabel("Password:")); fields.add(pfPass);
        fields.add(new JLabel("Phone (for registration):")); fields.add(tfPhone);

        panel.add(fields, BorderLayout.CENTER);

        JPanel buttons = new JPanel();
        JButton btnLogin = new JButton("Login");
        JButton btnRegister = new JButton("Register");
        JButton btnCancel = new JButton("Cancel");
        buttons.add(btnLogin); buttons.add(btnRegister); buttons.add(btnCancel);
        panel.add(buttons, BorderLayout.SOUTH);

        // Register should not allow creating admin (no admin checkbox)
        btnRegister.addActionListener(e -> {
            String user = tfUser.getText().trim();
            String pass = new String(pfPass.getPassword());
            String phone = tfPhone.getText().trim();
            if (user.isEmpty() || pass.isEmpty() || phone.isEmpty()) {
                JOptionPane.showMessageDialog(dialog, "All fields are required for registration.");
                return;
            }
            synchronized (users) {
                boolean exists = users.stream().anyMatch(u -> u.username.equals(user));
                if (exists) { JOptionPane.showMessageDialog(dialog, "Username already exists."); return; }
                users.add(new User(user, pass, phone, false)); // cannot create admin here
                saveUsers();
            }
            appendLog("New user registered: " + user);
            JOptionPane.showMessageDialog(dialog, "Registered and logged in as " + user);
            // auto-login
            synchronized (users) {
                currentUser = users.stream().filter(u -> u.username.equals(user)).findFirst().orElse(null);
            }
            dialog.dispose();
            refreshModels();
        });

        btnLogin.addActionListener(e -> {
            String user = tfUser.getText().trim();
            String pass = new String(pfPass.getPassword());
            synchronized (users) {
                Optional<User> u = users.stream().filter(x -> x.username.equals(user) && x.password.equals(pass)).findFirst();
                if (u.isPresent()) {
                    currentUser = u.get();
                    JOptionPane.showMessageDialog(dialog, "Welcome, " + currentUser.username);
                    appendLog("User logged in: " + currentUser.username);
                    // if admin, reveal all
                    if (currentUser.admin) {
                        synchronized (items) { items.forEach(it -> it.revealed = true); }
                        saveItems();
                    }
                    dialog.dispose();
                    refreshModels();
                    return;
                }
            }
            JOptionPane.showMessageDialog(dialog, "Invalid credentials.");
        });

        btnCancel.addActionListener(e -> dialog.dispose());

        dialog.setContentPane(panel);
        dialog.setVisible(true);
    }

    // ---------- Renderers ----------
    private class ShortRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object val, int idx, boolean isSel, boolean hasFocus) {
            super.getListCellRendererComponent(list, val, idx, isSel, hasFocus);
            if (val instanceof Item) {
                Item it = (Item) val;
                setText(formatItemShort(it));
            }
            return this;
        }
    }

    private class ShortRendererDetailed extends DefaultListCellRenderer {
        private final boolean admin;
        ShortRendererDetailed(boolean admin) { this.admin = admin; }
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object val, int idx, boolean isSel, boolean hasFocus) {
            super.getListCellRendererComponent(list, val, idx, isSel, hasFocus);
            if (val instanceof Item) {
                Item it = (Item) val;
                String text = it.id + ": " + it.title + " - " + it.status + " (" + it.place + ")";
                text += " Color:" + (admin ? it.color : maskForList(it.color));
                text += " Size:" + (admin ? it.size : maskForList(it.size));
                if (admin) text += " Owner:" + it.owner + " Phone:" + it.ownerPhone;
                setText(text);
            }
            return this;
        }
    }

    private String maskForList(String s) {
        if (s == null || s.isEmpty()) return "—";
        return "hidden";
    }

    // ---------- Utility ----------
    private String maskPhone(String ph) {
        if (ph == null) return "—";
        ph = ph.trim();
        if (ph.length() <= 4) return "";
        return "" + ph.substring(ph.length() - 4);
    }

    // ---------- Main ----------
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            LostAndFoundApp app = new LostAndFoundApp();
            app.setVisible(true);
        });
    }
}