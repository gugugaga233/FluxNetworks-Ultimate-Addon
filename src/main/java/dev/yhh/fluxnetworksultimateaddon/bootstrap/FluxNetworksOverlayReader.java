package dev.yhh.fluxnetworksultimateaddon.bootstrap;

import cpw.mods.jarhandling.JarContents;
import net.neoforged.fml.loading.moddiscovery.readers.JarModsDotTomlModFileReader;
import net.neoforged.neoforgespi.locating.IModFile;
import net.neoforged.neoforgespi.locating.IModFileReader;
import net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipInputStream;

/**
 * Discovers the supported Flux Networks JAR and attaches the addon's overlay before mod loading.
 * The upstream file and the extracted overlay are both checked against their release hashes.
 */
public final class FluxNetworksOverlayReader implements IModFileReader {
    private static final System.Logger LOGGER = System.getLogger(FluxNetworksOverlayReader.class.getName());
    private static final String OFFICIAL_SHA256 =
            "29E511B2D76F85BD247AA213A92BB059ECC037FCC3FED82BAFFCFF97B638D3A6";
    private static final String OVERLAY_SHA256 = readOverlayHash();
    private static final String OVERLAY_RESOURCE =
            "/META-INF/fluxnetworks-ultimate-addon/fluxnetworks-overlay.jar";
    private static final String FLUX_MAIN_CLASS = "sonar/fluxnetworks/FluxNetworks.class";

    private static volatile Path extractedOverlay;

    private static String readOverlayHash() {
        try (InputStream input = openPayloadResource("/META-INF/fluxnetworks-ultimate-addon/overlay.sha256")) {
            if (input == null) {
                throw new IllegalStateException("Missing embedded Flux Networks overlay hash");
            }
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII).trim();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the embedded Flux Networks overlay hash", exception);
        }
    }

    @Override
    public int getPriority() {
        return 500;
    }

    /**
     * Returns the combined mod if the candidate is the supported Flux Networks release.
     *
     * @param contents the candidate JAR contents
     * @param attributes loader discovery metadata to retain on the combined mod
     * @return the combined mod file, or {@code null} if this reader does not handle the candidate
     * @throws IllegalStateException if a Flux Networks JAR or the overlay fails verification
     */
    @Override
    public IModFile read(JarContents contents, ModFileDiscoveryAttributes attributes) {
        if (contents.findFile(FLUX_MAIN_CLASS).isEmpty()) {
            return null;
        }

        Path candidate = contents.getPrimaryPath();
        if (!Files.isRegularFile(candidate)) {
            return null;
        }

        String candidateHash = sha256(candidate);
        if (!OFFICIAL_SHA256.equals(candidateHash)) {
            throw new IllegalStateException("Flux Networks Ultimate Addon requires the unmodified official "
                    + "FluxNetworks-1.21.1-8.0.0.jar (SHA-256 " + OFFICIAL_SHA256 + "), but found "
                    + candidate + " with SHA-256 " + candidateHash);
        }

        Path overlay = extractOverlay();
        JarContents combined = JarContents.of(List.of(candidate, overlay));
        LOGGER.log(System.Logger.Level.INFO,
                "Applying Flux Networks Ultimate Addon overlay to {0}", candidate.getFileName());
        return JarModsDotTomlModFileReader.createModFile(combined, attributes.withReader(this));
    }

    private static String sha256(Path path) {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().withUpperCase().formatHex(digest.digest());
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot hash " + path, exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static Path extractOverlay() {
        Path cached = extractedOverlay;
        if (cached != null && Files.isRegularFile(cached) && OVERLAY_SHA256.equals(sha256(cached))) {
            return cached;
        }

        synchronized (FluxNetworksOverlayReader.class) {
            cached = extractedOverlay;
            if (cached != null && Files.isRegularFile(cached) && OVERLAY_SHA256.equals(sha256(cached))) {
                return cached;
            }

            Path directory = Path.of(System.getProperty("java.io.tmpdir"), "fluxnetworks-ultimate-addon");
            Path destination = directory.resolve("fluxnetworks-overlay-" + OVERLAY_SHA256 + ".jar");
            try {
                Files.createDirectories(directory);
                if (!Files.isRegularFile(destination) || !OVERLAY_SHA256.equals(sha256(destination))) {
                    Path temporary = Files.createTempFile(directory, "overlay-", ".tmp");
                    try (InputStream input = openPayloadResource(OVERLAY_RESOURCE)) {
                        if (input == null) {
                            throw new IllegalStateException("Missing embedded Flux Networks overlay payload");
                        }
                        Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
                    }
                    String actualHash = sha256(temporary);
                    if (!OVERLAY_SHA256.equals(actualHash)) {
                        Files.deleteIfExists(temporary);
                        throw new IllegalStateException("Embedded Flux Networks overlay is corrupt: expected "
                                + OVERLAY_SHA256 + ", found " + actualHash);
                    }
                    try {
                        Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ignored) {
                        Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot extract the Flux Networks overlay payload", exception);
            }
            extractedOverlay = destination;
            return destination;
        }
    }

    private static InputStream openPayloadResource(String path) throws IOException {
        InputStream standalone = FluxNetworksOverlayReader.class.getResourceAsStream(path);
        if (standalone != null) {
            return standalone;
        }
        InputStream nested = FluxNetworksOverlayReader.class.getResourceAsStream("/META-INF/dyson-bundle/flux.jar");
        if (nested == null) {
            return null;
        }
        try (ZipInputStream zip = new ZipInputStream(nested)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(path.substring(1))) {
                    return new ByteArrayInputStream(zip.readAllBytes());
                }
            }
            return null;
        }
    }

    @Override
    public String toString() {
        return "Flux Networks Ultimate overlay";
    }
}
