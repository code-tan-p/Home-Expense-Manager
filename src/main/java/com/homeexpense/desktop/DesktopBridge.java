package com.homeexpense.desktop;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javafx.application.Platform;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/**
 * What the pages can ask of the window. JavaFX's web view cannot save a file by itself, so a download (Excel, PDF,
 * CSV, a backup) goes through {@link #save}: the program fetches the file from its own address and asks where to
 * save it, like any desktop program. It is public because the web view calls it from the page's script.
 */
public final class DesktopBridge {

    private static final Pattern NAME = Pattern.compile("filename\\*=UTF-8''([^;]+)|filename=\"([^\"]*)\"|filename=([^;\\s]+)",
            Pattern.CASE_INSENSITIVE);

    private final Stage stage;
    private final int port;
    private final BiConsumer<String, String> tell;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    DesktopBridge(Stage stage, int port, BiConsumer<String, String> tell) {
        this.stage = stage;
        this.port = port;
        this.tell = tell;
    }

    /** Fetches {@code url} (a page of this program) with GET or POST, then asks where to save the result. */
    public void save(String url, String method) {
        URI target;
        try {
            target = URI.create("http://127.0.0.1:" + port + "/").resolve(url);
        } catch (IllegalArgumentException e) {
            return;
        }
        // Only this program's own address: a page can never make the window fetch anything else.
        if (!"127.0.0.1".equals(target.getHost()) || target.getPort() != port) {
            return;
        }
        boolean post = "POST".equalsIgnoreCase(method);
        Thread worker = new Thread(() -> {
            try {
                HttpRequest.Builder request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(120))
                        .header("Origin", "http://127.0.0.1:" + port);
                request = post ? request.POST(HttpRequest.BodyPublishers.noBody()) : request.GET();
                HttpResponse<byte[]> reply = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
                if (reply.statusCode() != 200) {
                    throw new IOException("The program answered " + reply.statusCode() + ".");
                }
                String name = fileName(reply.headers().firstValue("Content-Disposition").orElse(""), target);
                Platform.runLater(() -> chooseAndWrite(name, reply.body()));
            } catch (IOException | RuntimeException e) {
                Platform.runLater(() -> tell.accept("Could not save the file", "Nothing was saved. " + e.getMessage()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "desktop-download");
        worker.setDaemon(true);
        worker.start();
    }

    private void chooseAndWrite(String name, byte[] body) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save as");
        chooser.setInitialFileName(name);
        for (String folder : new String[] {"Downloads", "Documents"}) {
            Path candidate = Path.of(System.getProperty("user.home"), folder);
            if (Files.isDirectory(candidate)) {
                chooser.setInitialDirectory(candidate.toFile());
                break;
            }
        }
        java.io.File chosen = chooser.showSaveDialog(stage);
        if (chosen == null) {
            return;
        }
        try {
            Files.write(chosen.toPath(), body);
            tell.accept("Saved", "Saved to " + chosen.getAbsolutePath());
        } catch (IOException e) {
            tell.accept("Could not save the file", "Nothing was saved. " + e.getMessage());
        }
    }

    /** The file name the program suggested, kept to plain characters (no folders). */
    static String fileName(String contentDisposition, URI target) {
        String name = null;
        Matcher m = NAME.matcher(contentDisposition == null ? "" : contentDisposition);
        if (m.find()) {
            name = m.group(1) != null ? URLDecoder.decode(m.group(1).replace("+", "%2B"), StandardCharsets.UTF_8)
                    : m.group(2) != null ? m.group(2) : m.group(3);
        }
        if (name == null || name.isBlank()) {
            String path = target.getPath();
            name = path == null || path.endsWith("/") ? "download" : path.substring(path.lastIndexOf('/') + 1);
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "-").strip();
        return name.isEmpty() ? "download" : name;
    }
}
