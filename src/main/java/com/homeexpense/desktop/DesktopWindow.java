package com.homeexpense.desktop;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.util.Duration;
import netscape.javascript.JSObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The program's own window: the pages are shown inside it (JavaFX's built-in web view), so no browser opens.
 * It has a title, an icon and a normal close button that asks before stopping the program.
 *
 * <p>The web view cannot save files or print by itself, so downloads go through {@link DesktopBridge} and the page
 * hides its Print buttons (the PDF downloads do the same job).
 *
 * <p>For automatic checks only: {@code -Dhome-expense.desktop.snapshot=file.png} saves a picture of the page once it
 * has loaded, writes what the web view supports to the log, and stops the program;
 * {@code -Dhome-expense.desktop.start-path=/staff} chooses the page and
 * {@code -Dhome-expense.desktop.theme=dark} the colours.
 */
final class DesktopWindow {

    private static final Logger log = LoggerFactory.getLogger(DesktopWindow.class);

    private static volatile Stage stage;
    private static volatile DesktopBridge bridge;

    private DesktopWindow() {
    }

    /** Shows the window and returns true, or returns false when it cannot be shown (the caller then uses the browser). */
    static boolean open(ConfigurableApplicationContext context, int port) {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        CompletableFuture<Boolean> shown = new CompletableFuture<>();
        Runnable build = () -> {
            try {
                build(context, port);
                shown.complete(true);
            } catch (Throwable e) {
                log.warn("The program window could not be opened.", e);
                shown.complete(false);
            }
        };
        try {
            Platform.startup(build);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(build);
        }
        try {
            return shown.get(40, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("The program window did not open in time.", e);
            return false;
        }
    }

    private static void build(ConfigurableApplicationContext context, int port) throws Exception {
        Platform.setImplicitExit(false);
        WebView web = new WebView();
        web.setContextMenuEnabled(false);
        WebEngine engine = web.getEngine();
        engine.setUserAgent(engine.getUserAgent() + " HomeExpenseDesktop/1");
        // Without a folder of its own the web view forgets the Light / Dark choice every time the program closes.
        File webData = DesktopApp.dataDirectory().resolve("webview").toFile();
        if (webData.isDirectory() || webData.mkdirs()) {
            engine.setUserDataDirectory(webData);
        }

        Stage window = new Stage();
        window.setTitle("Home Expense Manager");
        try (InputStream in = DesktopWindow.class.getResourceAsStream("/desktop/icon.png")) {
            if (in != null) {
                window.getIcons().add(new Image(in));
            }
        }
        window.setScene(new Scene(new StackPane(web), 1280, 820));
        window.setMinWidth(760);
        window.setMinHeight(560);
        stage = window;
        bridge = new DesktopBridge(window, port, (title, text) -> inform(title, text));
        DesktopApp.setFocusHandler(DesktopWindow::focus);

        // JavaScript's own alert() and confirm() would otherwise do nothing in a web view.
        engine.setOnAlert(event -> inform("Home Expense Manager", event.getData()));
        engine.setConfirmHandler(message -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
            alert.initOwner(window);
            alert.setHeaderText(null);
            return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
        });

        // The window stays on this program's own pages; anything else opens in the system browser.
        engine.locationProperty().addListener((observable, before, after) -> {
            if (after != null && !ownAddress(after, port)) {
                Platform.runLater(() -> engine.getLoadWorker().cancel());
                DesktopApp.openExternal(after);
            }
        });

        String snapshot = System.getProperty("home-expense.desktop.snapshot");
        boolean[] first = {true};
        engine.getLoadWorker().stateProperty().addListener((observable, before, state) -> {
            switch (state) {
                case SUCCEEDED -> {
                    // The page's script looks for this to offer "save as" for downloads.
                    ((JSObject) engine.executeScript("window")).setMember("homeExpenseDesktop", bridge);
                    if (first[0]) {
                        first[0] = false;
                        log.info("Window shows {} (\"{}\")", engine.getLocation(), engine.getTitle());
                        if (snapshot != null) {
                            takeSnapshot(web, engine, snapshot, context);
                        }
                    }
                }
                case FAILED -> log.warn("The window could not load {}", engine.getLocation());
                default -> { }
            }
        });

        // Zoom for people who want larger text: Ctrl and + or -, Ctrl and 0 to go back; F5 reloads.
        window.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.isControlDown() && (event.getCode() == KeyCode.PLUS || event.getCode() == KeyCode.EQUALS
                    || event.getCode() == KeyCode.ADD)) {
                web.setZoom(Math.min(2.5, web.getZoom() + 0.1));
                event.consume();
            } else if (event.isControlDown() && (event.getCode() == KeyCode.MINUS || event.getCode() == KeyCode.SUBTRACT)) {
                web.setZoom(Math.max(0.5, web.getZoom() - 0.1));
                event.consume();
            } else if (event.isControlDown() && (event.getCode() == KeyCode.DIGIT0 || event.getCode() == KeyCode.NUMPAD0)) {
                web.setZoom(1.0);
                event.consume();
            } else if (event.getCode() == KeyCode.F5) {
                engine.reload();
                event.consume();
            }
        });

        window.setOnCloseRequest(event -> {
            event.consume();
            Alert ask = new Alert(Alert.AlertType.CONFIRMATION, "Stop the program? Your records are saved.",
                    ButtonType.YES, ButtonType.NO);
            ask.initOwner(window);
            ask.setHeaderText(null);
            ask.setTitle("Home Expense Manager");
            if (ask.showAndWait().orElse(ButtonType.NO) == ButtonType.YES) {
                window.hide();
                DesktopApp.stopProgram(context);
            }
        });

        window.show();
        String path = System.getProperty("home-expense.desktop.start-path", "/");
        engine.load("http://127.0.0.1:" + port + (path.startsWith("/") ? path : "/" + path));
    }

    /** Brings the window to the front (a second start of the program asks for this). */
    static boolean focus() {
        Stage window = stage;
        if (window == null) {
            return false;
        }
        Platform.runLater(() -> {
            window.setIconified(false);
            window.show();
            window.toFront();
            window.requestFocus();
        });
        return true;
    }

    private static boolean ownAddress(String location, int port) {
        try {
            URI uri = URI.create(location);
            if (uri.getScheme() == null || uri.getScheme().equals("about") || uri.getScheme().equals("data")) {
                return true;
            }
            return "127.0.0.1".equals(uri.getHost()) && uri.getPort() == port;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void inform(String title, String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, text, ButtonType.OK);
        alert.setTitle("Home Expense Manager");
        alert.setHeaderText(title);
        if (stage != null) {
            alert.initOwner(stage);
        }
        alert.show();
    }

    // ------------------------------------------------------------------ the automatic check

    private static void takeSnapshot(WebView web, WebEngine engine, String file, ConfigurableApplicationContext context) {
        // The colours are set first so the page has time to repaint before the picture is taken.
        String theme = System.getProperty("home-expense.desktop.theme");
        if ("dark".equals(theme) || "light".equals(theme)) {
            engine.executeScript("document.documentElement.setAttribute('data-theme','" + theme + "')");
        }
        PauseTransition wait = new PauseTransition(Duration.millis(2000));
        wait.setOnFinished(done -> {
            try {
                Object features = engine.executeScript("JSON.stringify({"
                        + "userAgent: navigator.userAgent,"
                        + "requestSubmit: typeof HTMLFormElement.prototype.requestSubmit,"
                        + "submitEvent: typeof SubmitEvent,"
                        + "dialog: typeof HTMLDialogElement,"
                        + "fetch: typeof fetch,"
                        + "closest: typeof Element.prototype.closest,"
                        + "inset: CSS.supports('inset', '0'),"
                        + "dvh: CSS.supports('height', '100dvh'),"
                        + "has: CSS.supports('selector(:has(a))'),"
                        + "gridMinmax: CSS.supports('grid-template-columns', 'repeat(auto-fill, minmax(min(100%, 10rem), 1fr))'),"
                        + "colorMix: CSS.supports('color', 'color-mix(in srgb, red, blue)'),"
                        + "darkQuery: window.matchMedia('(prefers-color-scheme: dark)').matches,"
                        + "isDesktopFlag: document.documentElement.classList.contains('is-desktop'),"
                        + "bridge: typeof window.homeExpenseDesktop,"
                        + "textLength: document.body.innerText.length,"
                        + "title: document.title,"
                        + "main: !!document.querySelector('main'),"
                        + "sidebarWidth: document.querySelector('.sidebar') ? Math.round(document.querySelector('.sidebar').getBoundingClientRect().width) : null,"
                        + "overflowX: document.documentElement.scrollWidth > document.documentElement.clientWidth"
                        + "})");
                log.info("Web view features: {}", features);
                WritableImage image = web.snapshot(null, null);
                PixelReader reader = image.getPixelReader();
                BufferedImage out = new BufferedImage((int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < out.getHeight(); y++) {
                    for (int x = 0; x < out.getWidth(); x++) {
                        out.setRGB(x, y, reader.getArgb(x, y));
                    }
                }
                javax.imageio.ImageIO.setUseCache(false);
                if (!javax.imageio.ImageIO.write(out, "png", new File(file))) {
                    throw new java.io.IOException("No PNG writer is available in this Java.");
                }
                log.info("Snapshot saved to {}", file);
            } catch (Exception e) {
                log.warn("Snapshot failed", e);
            } finally {
                DesktopApp.stopProgram(context);
            }
        });
        wait.play();
    }
}
