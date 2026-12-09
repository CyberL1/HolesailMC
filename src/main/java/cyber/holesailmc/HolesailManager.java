package cyber.holesailmc;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipInputStream;

public class HolesailManager {
    private static final HolesailManager instance = new HolesailManager();
    private static final HashMap<String, Connection> connections = new HashMap<>();

    public record Connection(
            String key,
            int port,
            ProcessHandle handle
    ) {}

    public static HolesailManager getInstance() {
        return instance;
    }

    public Path GetBinaryDirectory() {
        return HolesailMC.modDirectory.resolve("bin");
    }

    public Path GetBinaryFile() {
        boolean isWindows = System.getProperty("os.name").toLowerCase().startsWith("win");
        return GetBinaryDirectory().resolve("holesail" + (isWindows ? ".exe" : ""));
    }

    public CompletableFuture<Void> DownloadHolesail() {
        if (!connections.isEmpty()) {
            for (Connection connection : connections.values()) {
                connection.handle.destroy();
            }
        }

        try (HttpClient httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(30)).build()) {
            InputStream releaseManifestInputStream = HolesailMC.class.getResourceAsStream("/assets/" + HolesailMC.MOD_ID + "/release-manifest.json");

            if (releaseManifestInputStream == null) {
                throw new RuntimeException("releaseManifestInputStream == null");
            }

            InputStreamReader releaseManifestReader = new InputStreamReader(releaseManifestInputStream, StandardCharsets.UTF_8);
            JsonObject releaseManifest = JsonParser.parseReader(releaseManifestReader).getAsJsonObject();

            String targetAsset = String.format("%s-%s.zip", getNormalizedOsName(), System.getProperty("os.arch")).toLowerCase().replace("amd", "x").replace("aarch", "arm");
            HolesailMC.LOGGER.info("Downloading {}", targetAsset);

            HttpRequest assetDownloadRequest = HttpRequest.newBuilder().GET().uri(URI.create(String.format("https://github.com/holesail/holesail/releases/download/%s/%s", releaseManifest.get("tag").getAsString(), targetAsset))).header("User-Agent", "HolesailMC/1.0").build();

            return httpClient.sendAsync(assetDownloadRequest, HttpResponse.BodyHandlers.ofFile(HolesailMC.modDirectory.resolve(targetAsset))).thenAcceptAsync(assetResponse -> {
                try {
                    if (assetResponse.statusCode() != 200) {
                        throw new RuntimeException("Status not 200: " + assetResponse.statusCode());
                    }

                    Path downloadedZip = assetResponse.body();

                    MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");

                    byte[] bytes = Files.readAllBytes(downloadedZip);
                    byte[] digestedBytes = messageDigest.digest(bytes);

                    String zipChecksum = HexFormat.of().formatHex(digestedBytes);

                    HolesailMC.LOGGER.info("Verifying checksum: {}", zipChecksum);

                    String expectedChecksum = releaseManifest.get("checksums").getAsJsonObject().get(getNormalizedOsName()).getAsJsonObject().get(System.getProperty("os.arch").toLowerCase()).getAsString();

                    if (!Objects.equals(expectedChecksum, zipChecksum)) {
                        Files.deleteIfExists(HolesailMC.modDirectory.resolve(targetAsset));
                        throw new RuntimeException("Checksum mismatch: expected: " + expectedChecksum + ", got: " + zipChecksum);
                    }

                    ZipInputStream zipInputStream = new ZipInputStream(Files.newInputStream(downloadedZip));

                    while (zipInputStream.getNextEntry() != null) {
                        Files.createDirectories(GetBinaryDirectory());
                        Files.copy(zipInputStream, GetBinaryFile(), StandardCopyOption.REPLACE_EXISTING);
                    }

                    if (!GetBinaryFile().toFile().canExecute()) GetBinaryFile().toFile().setExecutable(true);
                    Files.deleteIfExists(HolesailMC.modDirectory.resolve(targetAsset));
                } catch (NoSuchAlgorithmException | IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    public HashMap<String, Connection> GetConnections() {
        return connections;
    }

    public Process StartProcessFor(String key) throws IOException {
        ProcessBuilder processBuilder;
        int port;

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            port = serverSocket.getLocalPort();
            processBuilder = new ProcessBuilder(GetBinaryFile().toFile().getAbsolutePath(), key, "--port", String.valueOf(port)).directory(GetBinaryDirectory().toFile());
        }

        try {
            Process process = processBuilder.start();
            connections.put(key, new Connection(key, port, process.toHandle()));
            return process;
        } catch (IOException e) {
            throw new RuntimeException("Failed to start Holesail process:", e);
        }
    }

    public Process StartProcessFor(int port) {
        ProcessBuilder processBuilder = new ProcessBuilder(GetBinaryFile().toFile().getAbsolutePath(), "--live", String.valueOf(port)).directory(GetBinaryDirectory().toFile());

        try {
            Process process = processBuilder.start();
            connections.put(String.valueOf(port), new Connection(String.valueOf(port), port, process.toHandle()));
            return process;
        } catch (IOException e) {
            throw new RuntimeException("Failed to start Holesail process:", e);
        }
    }

    public void StopConnection(Connection connection) {
        connection.handle().destroy();
        connections.remove(connection.key(), connection);
    }

    private String getNormalizedOsName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

        return switch (os) {
            case String s when s.startsWith("win") -> "win32";
            case String s when s.startsWith("mac") -> "darwin";
            default -> os;
        };
    }
}