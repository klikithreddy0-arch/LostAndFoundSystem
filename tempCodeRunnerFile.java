import java.io.*;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.concurrent.CopyOnWriteArrayList;

class Item implements Serializable {
    int id;
    String name;
    String place;
    List<String> features;
    String status; // LOST, FOUND, RETURNED
    String userId;
    String dateTime;

    Item(int id, String name, String place, List<String> features, String status, String userId) {
        this.id = id;
        this.name = name;
        this.place = place;
        this.features = new ArrayList<>(features);
        this.status = status;
        this.userId = userId;
        this.dateTime = new SimpleDateFormat("dd-MM-yyyy HH:mm:ss").format(new Date());
    }

    @Override
    public String toString() {
        return "[ID " + id + "] " + name +
                " | Status: " + status +
                " | Reported by: " + userId +
                " | Date: " + dateTime +
                " | Place: " + (status.equals("FOUND") ? "(hidden until verification)" : place);
    }
}

// AutoSaveThread for multithreading auto-save
class AutoSaveThread extends Thread {
    private final List<Item> items;
    private final String filename;
    private volatile boolean running = true;

    AutoSaveThread(List<Item> items, String filename) {
        this.items = items;
        this.filename = filename;
    }

    public void stopSaving() {
        running = false;
    }

    @Override
    public void run() {
        while (running) {
            try {
                Thread.sleep(30000); // save every 30 seconds
                synchronized (items) {
                    saveToFile();
                }
            } catch (InterruptedException e) {
                System.out.println("AutoSaveThread interrupted.");
            }
        }
    }

    private void saveToFile() {
        try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(filename))) {
            oos.writeObject(new ArrayList<>(items));
        } catch (IOException e) {
            System.out.println("Error auto-saving data: " + e.getMessage());
        }
    }
}

public class LostAndFoundSystem {
    private static final String DATA_FILE = "lostfound_data.ser"; // binary file for auto-save
    private static final String READABLE_FILE = "lostfound_readable.txt"; // human-readable file
    private static int idCounter = 1;
    private static final List<Item> items = new CopyOnWriteArrayList<>();
    private static final Scanner sc = new Scanner(System.in);
    private static String currentUser;
    private static AutoSaveThread autoSaveThread;

    // Input methods
    private static String getString(String prompt) {
        System.out.print(prompt);
        return sc.nextLine().trim();
    }

    private static int getInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                return Integer.parseInt(sc.nextLine().trim());
            } catch (NumberFormatException e) {
                System.out.println("Enter a valid number!");
            }
        }
    }

    // Load data from binary file
    private static void loadData() {
        File f = new File(DATA_FILE);
        if (!f.exists()) return;
        try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(f))) {
            List<Item> loaded = (List<Item>) ois.readObject();
            items.addAll(loaded);
            idCounter = loaded.stream().mapToInt(i -> i.id).max().orElse(0) + 1;
        } catch (Exception e) {
            System.out.println("Failed to load data: " + e.getMessage());
        }
    }

    // Report lost or found item
    private static void reportItem(String status) {
        String name = getString("Enter item name: ");
        String place = getString("Enter place " + (status.equals("LOST") ? "lost: " : "found: "));
        String color = getString("Enter color: ");
        String size = getString("Enter size: ");
        String unique = getString("Enter unique feature: ");
        List<String> features = Arrays.asList(color, size, unique);
        items.add(new Item(idCounter++, name, place, features, status, currentUser));
        System.out.println(status + " item recorded.");
        saveReadableFile();
    }

    // Display items
    private static void displayItems(String type) {
        boolean any = false;
        for (Item it : items) if (it.status.equals(type)) { System.out.println(it); any = true; }
        if (!any) System.out.println("No " + type.toLowerCase() + " items found.");
    }

    // Count matching features for verification
    private static int countMatches(List<String> lostFeatures, List<String> verifyFeatures) {
        int matches = 0;
        for (int i = 0; i < lostFeatures.size(); i++) {
            if (lostFeatures.get(i).equalsIgnoreCase(verifyFeatures.get(i))) matches++;
        }
        return matches;
    }

    // Claim lost item
    private static void claimItem() {
        int lid = getInt("Enter Lost Item ID: ");
        int fid = getInt("Enter Found Item ID: ");

        Item lost = null, found = null;
        for (Item it : items) {
            if (it.id == lid && it.status.equals("LOST")) lost = it;
            if (it.id == fid && it.status.equals("FOUND")) found = it;
        }

        if (lost == null || found == null) { System.out.println("Invalid IDs."); return; }
        if (!lost.name.equalsIgnoreCase(found.name)) { System.out.println("Names do not match."); return; }

        System.out.println("Enter features for verification:");
        String vcolor = getString("Color: ");
        String vsize = getString("Size: ");
        String vfeature = getString("Unique feature: ");
        List<String> verify = Arrays.asList(vcolor, vsize, vfeature);

        int matches = countMatches(lost.features, verify);
        if (matches >= 2) {
            lost.status = "RETURNED";
            found.status = "RETURNED";
            System.out.println("Verified. Item returned. Collect from: " + found.place);
            saveReadableFile();
        } else System.out.println("Verification failed.");
    }

    // Save readable text file
    private static void saveReadableFile() {
        try (PrintWriter pw = new PrintWriter(new FileWriter(READABLE_FILE))) {
            pw.println("======= LOST & FOUND ITEMS =======\n");

            pw.println("----- LOST ITEMS -----");
            boolean anyLost = false;
            for (Item it : items) if (it.status.equals("LOST")) { pw.println(it); anyLost = true; }
            if (!anyLost) pw.println("No lost items.");

            pw.println("\n----- FOUND ITEMS -----");
            boolean anyFound = false;
            for (Item it : items) if (it.status.equals("FOUND")) { pw.println(it); anyFound = true; }
            if (!anyFound) pw.println("No found items.");

            pw.println("\n----- RETURNED ITEMS -----");
            boolean anyReturned = false;
            for (Item it : items) if (it.status.equals("RETURNED")) { pw.println(it); anyReturned = true; }
            if (!anyReturned) pw.println("No returned items.");

            pw.println("\n======= END OF LIST =======");
        } catch (IOException e) {
            System.out.println("Error writing readable file: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        loadData();
        autoSaveThread = new AutoSaveThread(items, DATA_FILE);
        autoSaveThread.start();

        System.out.print("Enter your User ID: ");
        currentUser = sc.nextLine().trim();

        while (true) {
            System.out.println("\n=========== LOST & FOUND ===========");
            System.out.println("1. Report Lost Item");
            System.out.println("2. Report Found Item");
            System.out.println("3. Display Lost Items");
            System.out.println("4. Display Found Items");
            System.out.println("5. Claim Item");
            System.out.println("6. Exit");
            int ch = getInt("Enter choice: ");

            switch (ch) {
                case 1 -> reportItem("LOST");
                case 2 -> reportItem("FOUND");
                case 3 -> displayItems("LOST");
                case 4 -> displayItems("FOUND");
                case 5 -> claimItem();
                case 6 -> {
                    autoSaveThread.stopSaving();
                    System.out.println("Exiting... Goodbye.");
                    return;
                }
                default -> System.out.println("Invalid choice.");
            }
        }
    }
}
