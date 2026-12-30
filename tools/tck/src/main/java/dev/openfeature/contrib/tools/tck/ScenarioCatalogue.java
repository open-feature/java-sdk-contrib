package dev.openfeature.contrib.tools.tck;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import io.cucumber.core.feature.FeatureParser;
import io.cucumber.core.gherkin.Pickle;
import io.cucumber.core.resource.Resource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The scenarios a run has to account for, compiled by the runner's own parser: the canonical ones
 * this artifact ships, and the adopter's under {@code extensions/}.
 */
final class ScenarioCatalogue {

    private static final String SUFFIX = ".feature";

    /** One scenario; for an outline, one row. */
    static final class Entry {

        final String uri;
        final int line;
        final String name;
        final List<String> tags;

        Entry(String uri, int line, String name, List<String> tags) {
            this.uri = uri;
            this.line = line;
            this.name = name;
            this.tags = tags;
        }

        static String key(URI uri, int line) {
            return uri + ":" + line;
        }

        String key() {
            return uri + ":" + line;
        }

        Set<Capability> capabilities() {
            Set<Capability> capabilities = EnumSet.noneOf(Capability.class);
            tags.forEach(tag -> Capability.fromTag(tag).ifPresent(capabilities::add));
            return capabilities;
        }

        @Override
        public String toString() {
            return uri.replaceFirst("^classpath:", "") + ":" + line + " \"" + name + "\"";
        }
    }

    /** The adopter's scenarios, and the feature files that have none. */
    static final class Extensions {

        final List<Entry> scenarios = new ArrayList<>();
        final List<String> withoutScenario = new ArrayList<>();
    }

    private ScenarioCatalogue() {}

    /**
     * The canonical scenarios, read from this artifact's own code source rather than through the
     * classloader, where another root could answer for the same name.
     */
    static List<Entry> canonical() {
        List<Entry> entries = new ArrayList<>();
        canonicalFiles()
                .forEach((name, content) ->
                        entries.addAll(compile("classpath:" + ProviderTck.FEATURES + "/" + name, content)));
        if (entries.isEmpty()) {
            throw new IllegalStateException("The tck artifact holds no canonical scenario; it is not intact.");
        }
        return entries;
    }

    /**
     * Fails unless what the run would discover under {@code gherkin/} is exactly what this artifact
     * ships, and unless the shipped scenarios and {@link Capability} still agree.
     */
    static void requireIntact(ClassLoader loader) {
        Map<String, byte[]> own = canonicalFiles();
        for (URL root : roots(loader, ProviderTck.FEATURES)) {
            featuresUnder(root).forEach((name, content) -> {
                if (!Arrays.equals(own.get(name), content)) {
                    throw new IllegalStateException(root + "/" + name + " adds to or replaces the canonical set. "
                            + ProviderTck.FEATURES + "/ belongs to the TCK; put your own scenarios in "
                            + ProviderTck.EXTENSIONS + "/.");
                }
            });
        }

        Set<Capability> gating = EnumSet.noneOf(Capability.class);
        for (Entry entry : canonical()) {
            for (String tag : entry.tags) {
                Capability capability = Capability.fromTag(tag)
                        .orElseThrow(() -> new IllegalStateException(
                                entry + " carries " + tag + ", a tag this version of the TCK does not know."));
                if (capability.reserved()) {
                    throw new IllegalStateException(entry + " carries the reserved tag " + tag + ".");
                }
                gating.add(capability);
            }
        }
        List<Capability> unused = Arrays.stream(Capability.values())
                .filter(capability -> !capability.reserved() && !gating.contains(capability))
                .collect(Collectors.toList());
        if (!unused.isEmpty()) {
            throw new IllegalStateException("No canonical scenario is gated by " + unused
                    + "; the packaged scenarios are not the ones this version of the TCK was built for.");
        }
    }

    /** The scenarios of every feature file under {@code extensions/} on the classpath. */
    static Extensions extensions(ClassLoader loader) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (URL root : roots(loader, ProviderTck.EXTENSIONS)) {
            // the first root wins, as it does for the runner
            featuresUnder(root).forEach(files::putIfAbsent);
        }
        Extensions extensions = new Extensions();
        files.forEach((name, content) -> {
            String uri = "classpath:" + ProviderTck.EXTENSIONS + "/" + name;
            List<Entry> entries = compile(uri, content);
            if (entries.isEmpty()) {
                extensions.withoutScenario.add(uri.replaceFirst("^classpath:", ""));
            }
            extensions.scenarios.addAll(entries);
        });
        return extensions;
    }

    static List<Entry> compile(String uri, byte[] content) {
        Resource resource = new Resource() {
            @Override
            public URI getUri() {
                return URI.create(uri.replace(" ", "%20"));
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(content);
            }
        };
        return new FeatureParser(UUID::randomUUID)
                .parseResource(resource)
                .map(feature -> feature.getPickles().stream()
                        .map((Pickle pickle) -> new Entry(
                                resource.getUri().toString(),
                                pickle.getLocation().getLine(),
                                pickle.getName(),
                                pickle.getTags()))
                        .collect(Collectors.toList()))
                .orElse(Collections.emptyList());
    }

    @SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "this class's own code source")
    private static Map<String, byte[]> canonicalFiles() {
        CodeSource source = ScenarioCatalogue.class.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            throw new IllegalStateException(
                    "The tck code source is not visible to this JVM, so the canonical set cannot be established.");
        }
        Map<String, byte[]> files;
        try {
            URL location = source.getLocation();
            Path path = Paths.get(location.toURI());
            files = Files.isDirectory(path)
                    ? inDirectory(path.resolve(ProviderTck.FEATURES))
                    : inJar(path, ProviderTck.FEATURES + "/");
        } catch (URISyntaxException | IOException e) {
            throw new IllegalStateException("Could not read the canonical set from " + source.getLocation(), e);
        }
        return files;
    }

    private static List<URL> roots(ClassLoader loader, String directory) {
        try {
            return Collections.list(loader.getResources(directory));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list " + directory + "/ on the classpath", e);
        }
    }

    /** Feature files below one classpath directory, by their path relative to it. */
    @SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "a classpath root the JVM reported")
    private static Map<String, byte[]> featuresUnder(URL root) {
        try {
            if ("file".equals(root.getProtocol())) {
                return inDirectory(Paths.get(root.toURI()));
            }
            URLConnection connection = root.openConnection();
            if (connection instanceof JarURLConnection) {
                JarURLConnection jar = (JarURLConnection) connection;
                return inJar(Paths.get(jar.getJarFileURL().toURI()), jar.getEntryName() + "/");
            }
            throw new IllegalStateException(
                    "Cannot list the feature files under " + root + ", so the scenario set cannot be established.");
        } catch (URISyntaxException | IOException e) {
            throw new IllegalStateException("Could not read the feature files under " + root, e);
        }
    }

    private static Map<String, byte[]> inDirectory(Path directory) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        if (!Files.isDirectory(directory)) {
            return files;
        }
        List<Path> found;
        try (Stream<Path> paths = Files.walk(directory)) {
            found = paths.filter(path -> path.toString().endsWith(SUFFIX))
                    .sorted()
                    .collect(Collectors.toList());
        }
        for (Path path : found) {
            files.put(directory.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
        }
        return files;
    }

    private static Map<String, byte[]> inJar(Path jar, String prefix) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            Enumeration<JarEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && name.startsWith(prefix) && name.endsWith(SUFFIX)) {
                    try (InputStream in = file.getInputStream(entry)) {
                        files.put(name.substring(prefix.length()), readAll(in));
                    }
                }
            }
        }
        return files;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
