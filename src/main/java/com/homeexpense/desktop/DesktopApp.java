package com.homeexpense.desktop;

import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import com.homeexpense.HomeExpenseManagerApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The installed (desktop) way of running the program: {@code -Dhome-expense.desktop=true}.
 *
 * <p>It is the same program, used on one computer with no internet. Starting it opens the program's own window
 * ({@link DesktopWindow}), with the pages shown inside it; no browser opens. The window is served from
 * {@code http://127.0.0.1:8080/}, an address only this computer can reach. There is no sign-in: it is one household on
 * one computer, as in the original design. Starting it a second time brings the first window to the front.
 *
 * <p>Only if the window cannot be opened on a computer (for example a missing system library) does it fall back to
 * opening the browser with a small window that has "Open in browser" and "Stop and close".
 *
 * <p>Nothing here changes how the records are worked out or stored; they stay in the same data folder
 * ({@code ~/.home-expense-manager}), so a backup made on this computer restores anywhere.
 */
public final class DesktopApp {

    /** The name of the switch that turns this mode on. */
    public static final String SWITCH = "home-expense.desktop";

    private static final Color INK = new Color(0x2E, 0x3A, 0x2F);
    private static final Color SAND = new Color(0xD9, 0xC9, 0xB2);
    private static final Color PAPER = new Color(0xF8, 0xF6, 0xEE);

    private static final AtomicReference<BooleanSupplier> FOCUS = new AtomicReference<>(() -> false);

    private DesktopApp() {
    }

    /** The window registers how to bring itself to the front. */
    static void setFocusHandler(BooleanSupplier handler) {
        FOCUS.set(handler);
    }

    /** Called when another copy of the program is started: brings this copy's window to the front. */
    public static boolean focusWindow() {
        return FOCUS.get().getAsBoolean();
    }

    /** Asks the copy that is already running to show its window. */
    static boolean askRunningCopyToShow(int port) {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            HttpResponse<Void> reply = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/desktop/focus"))
                    .timeout(Duration.ofSeconds(3)).header("Origin", "http://127.0.0.1:" + port)
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
            return reply.statusCode() == 204;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static boolean requested() {
        return Boolean.getBoolean(SWITCH);
    }

    /** The data folder, worked out the same way as {@code home-expense.data-dir} in application.properties. */
    static Path dataDirectory() {
        String set = System.getProperty("home-expense.data-dir");
        if (set == null || set.isBlank()) {
            set = System.getenv("HOME_EXPENSE_DATA_DIR");
        }
        return set == null || set.isBlank()
                ? Path.of(System.getProperty("user.home"), ".home-expense-manager")
                : Path.of(set);
    }

    static int port() {
        String set = System.getProperty("server.port");
        if (set == null || set.isBlank()) {
            set = System.getenv("SERVER_PORT");
        }
        try {
            return set == null || set.isBlank() ? 8080 : Integer.parseInt(set.strip());
        } catch (NumberFormatException e) {
            return 8080;
        }
    }

    static String address(int port) {
        return "http://127.0.0.1:" + port + "/";
    }

    /** True when this program is already answering on that port (so a second start only opens the browser). */
    static boolean alreadyRunning(int port) {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
            HttpResponse<String> reply = client.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/actuator/health")).timeout(Duration.ofSeconds(3)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            return reply.statusCode() == 200 && reply.body().contains("\"UP\"");
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static void run(String[] args) {
        // One household, no sign-in, and a log file: there is no console window in the installed program.
        defaultProperty("home-expense.fixed-household", "1");
        defaultProperty("logging.file.name", dataDirectory().resolve("logs").resolve("home-expense.log").toString());
        int port = port();
        if (alreadyRunning(port)) {
            if (!askRunningCopyToShow(port)) {
                openExternal(address(port));
            }
            return;
        }
        boolean window = !GraphicsEnvironment.isHeadless();
        try {
            new SpringApplicationBuilder(HomeExpenseManagerApplication.class)
                    .headless(!window)
                    .listeners(event -> {
                        if (event instanceof ApplicationReadyEvent ready) {
                            boolean shown = false;
                            if (window) {
                                try {
                                    shown = DesktopWindow.open(ready.getApplicationContext(), port);
                                } catch (Throwable e) {
                                    // For example a missing system library for the web view: use the browser instead.
                                    System.err.println("The program window could not start: " + e);
                                }
                            }
                            if (!shown) {
                                openExternal(address(port));
                                if (window) {
                                    SwingUtilities.invokeLater(() -> showWindow(ready.getApplicationContext(), port));
                                }
                            }
                        }
                    })
                    .run(args);
        } catch (RuntimeException | Error e) {
            reportFailure(e, port, window);
            System.exit(1);
        }
    }

    private static void defaultProperty(String name, String value) {
        if (System.getProperty(name) == null) {
            System.setProperty(name, value);
        }
    }

    // ------------------------------------------------------------------ browser

    /**
     * Opens an address in the system browser. The system's own opener is used first: java.awt.Desktop would load a
     * second graphics toolkit next to the program's window.
     */
    static void openExternal(String url) {
        String os = System.getProperty("os.name", "").toLowerCase();
        List<String> opener = os.contains("win") ? List.of("rundll32", "url.dll,FileProtocolHandler", url)
                : os.contains("mac") ? List.of("open", url) : List.of("xdg-open", url);
        try {
            new ProcessBuilder(opener).inheritIO().start();
            return;
        } catch (IOException | RuntimeException e) {
            // Try Java's own way.
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (IOException | RuntimeException e) {
            // Nothing else to try.
        }
        System.out.println("Home Expense Manager is running. Open " + url + " in your browser.");
    }

    // ------------------------------------------------------------------ the small window

    private static void showWindow(ConfigurableApplicationContext context, int port) {
        JFrame frame = new JFrame("Home Expense Manager");
        frame.setIconImage(icon(64));
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(PAPER);
        panel.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));

        JLabel title = new JLabel("Home Expense Manager is running");
        title.setFont(new Font(Font.DIALOG, Font.BOLD, 16));
        title.setForeground(INK);
        JLabel note = new JLabel("<html>Use it in your browser. Your records stay on this computer.<br>"
                + "Keep this window open (you can minimise it). Close it to stop the program.</html>");
        note.setFont(new Font(Font.DIALOG, Font.PLAIN, 13));
        note.setForeground(INK);

        JButton open = button("Open in browser", true);
        open.addActionListener(e -> openExternal(address(port)));
        JButton stop = button("Stop and close", false);
        Runnable ask = () -> {
            int answer = JOptionPane.showConfirmDialog(frame, "Stop the program? Your records are saved.",
                    "Home Expense Manager", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) {
                frame.dispose();
                stopProgram(context);
            }
        };
        stop.addActionListener(e -> ask.run());
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                ask.run();
            }
        });

        JPanel buttons = new JPanel();
        buttons.setLayout(new BoxLayout(buttons, BoxLayout.X_AXIS));
        buttons.setOpaque(false);
        buttons.setAlignmentX(0f);
        buttons.add(open);
        buttons.add(Box.createRigidArea(new Dimension(10, 0)));
        buttons.add(stop);
        title.setAlignmentX(0f);
        note.setAlignmentX(0f);
        panel.add(title);
        panel.add(Box.createRigidArea(new Dimension(0, 8)));
        panel.add(note);
        panel.add(Box.createRigidArea(new Dimension(0, 14)));
        panel.add(buttons);

        frame.setContentPane(panel);
        frame.pack();
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
    }

    private static JButton button(String text, boolean primary) {
        JButton b = new JButton(text);
        b.setFont(new Font(Font.DIALOG, Font.BOLD, 13));
        b.setFocusPainted(false);
        if (primary) {
            b.setBackground(new Color(0x5A, 0x6D, 0x4B));
            b.setForeground(Color.WHITE);
        }
        return b;
    }

    /** Stops the program cleanly (the database is closed), then ends the process. */
    static void stopProgram(ConfigurableApplicationContext context) {
        Thread stopper = new Thread(() -> {
            try {
                context.close();
            } finally {
                System.exit(0);
            }
        }, "stop-program");
        stopper.setDaemon(false);
        stopper.start();
    }

    private static BufferedImage icon(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        var g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(INK);
        g.fillRoundRect(0, 0, size, size, size / 4, size / 4);
        g.setColor(SAND);
        g.setFont(new Font(Font.DIALOG, Font.BOLD, (int) (size * 0.62)));
        var metrics = g.getFontMetrics();
        String rupee = metrics.getFont().canDisplay('₹') ? "₹" : "R";
        g.drawString(rupee, (size - metrics.stringWidth(rupee)) / 2, (size - metrics.getHeight()) / 2 + metrics.getAscent());
        g.dispose();
        return image;
    }

    // ------------------------------------------------------------------ when it cannot start

    private static void reportFailure(Throwable error, int port, boolean window) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String text = root.getMessage() == null ? root.toString() : root.getMessage();
        String message = "Home Expense Manager could not start.\n\n"
                + (text.toLowerCase().contains("address already in use") || text.toLowerCase().contains("port")
                ? "Another program is using port " + port + ". Close it and start again.\n\n" : "")
                + "Your records were not changed. Details are in the file home-expense.log in the folder\n"
                + dataDirectory().resolve("logs");
        System.err.println(message + "\n" + text);
        if (window) {
            JOptionPane.showMessageDialog(null, message, "Home Expense Manager", JOptionPane.ERROR_MESSAGE);
        }
    }
}
