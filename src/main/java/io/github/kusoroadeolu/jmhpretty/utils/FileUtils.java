package io.github.kusoroadeolu.jmhpretty.utils;

import com.google.gson.JsonParseException;
import io.github.kusoroadeolu.jmhpretty.engine.ResultMerger;
import io.github.kusoroadeolu.jmhpretty.engine.SettingsCheck;
import io.github.kusoroadeolu.jmhpretty.mapper.RawResultMapper;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;

import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;


public final class FileUtils {

    private FileUtils() {}

    public static Path toPath(String path) {
        return Path.of(path).toAbsolutePath().normalize();
    }

    public static ParsedRun readJmhJson(String filePath) {
        try (Reader reader = new FileReader(filePath)) {
            return RawResultMapper.parse(reader);
        } catch (IOException e) {
            throw new ParseFailedException("Could not read %s: %s".formatted(filePath, e.getMessage()));
        } catch (JsonParseException e) {
            throw new ParseFailedException("%s is not valid JSON. It may be cut off, or not a JMH '-rf json' file.".formatted(filePath));
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException | UnsupportedOperationException e) {
            // Gson throws the last three when a field holds a different type than expected.
            throw new ParseFailedException("%s does not look like JMH '-rf json' output: %s".formatted(filePath, e.getMessage()));
        }
    }

    /**
     * Reads and joins the results of every input: a file, a folder, or a pattern such as {@code jmh-*.json}.
     * An unreadable file is an error when it was named, and skipped with a warning when a folder or pattern found it.
     */
    public static ParsedRun readAll(List<String> inputs) {
        Map<Path, Boolean> named = new LinkedHashMap<>();
        for (String input : inputs) {
            List<Path> found = find(input);
            boolean isNamed = found.size() == 1 && !isPattern(input) && !Files.isDirectory(toPath(input));
            for (Path p : found) named.merge(p, isNamed, Boolean::logicalOr);
        }

        Map<Path, ParsedRun> runs = new LinkedHashMap<>();
        named.forEach((path, isNamed) -> {
            try {
                runs.put(path, readJmhJson(path.toString()));
            } catch (ParseFailedException e) {
                if (isNamed) throw e;
                System.err.println("Warning: skipped a file. " + e.getMessage());
            }
        });

        SequencedMap<String, ParsedRun> byName = new LinkedHashMap<>();
        runs.forEach((path, run) -> byName.put(displayName(path, runs.keySet()), run));
        for (String difference : SettingsCheck.differences(byName)) {
            System.err.println("Warning: these files were measured differently. " + difference);
        }
        return ResultMerger.merge(byName);
    }

    private static List<Path> find(String input) {
        // The shell normally expands patterns, but PowerShell passes them on. Windows rejects "*" in a Path,
        // so the pattern has to be split off first.
        if (isPattern(input)) {
            int slash = Math.max(input.lastIndexOf('/'), input.lastIndexOf('\\'));
            String folder = slash < 0 ? "." : input.substring(0, slash + 1);
            if (isPattern(folder)) throw new ParseFailedException("Only the file name can contain * or ?: " + input);
            List<Path> found = list(toPath(folder), input.substring(slash + 1));
            if (found.isEmpty()) throw new ParseFailedException("No files match " + input);
            return found;
        }

        Path path = toPath(input);
        if (Files.isRegularFile(path)) return List.of(path);
        if (!Files.isDirectory(path)) throw new ParseFailedException("No such file or folder: " + path);

        List<Path> found = list(path, "*.json");
        if (found.isEmpty()) throw new ParseFailedException("No .json files in " + path);
        return found;
    }

    private static boolean isPattern(String input) {
        return input.contains("*") || input.contains("?");
    }

    private static List<Path> list(Path folder, String pattern) {
        PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + pattern);
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(p -> matcher.matches(p.getFileName()) && Files.isRegularFile(p)).sorted().toList();
        } catch (IOException e) {
            throw new ParseFailedException("Could not read folder " + folder + ": " + e.getMessage());
        }
    }

    /** The file name without ".json", or the whole path when another file has the same name. */
    private static String displayName(Path path, Collection<Path> all) {
        long sameName = all.stream().filter(p -> p.getFileName().equals(path.getFileName())).count();
        if (sameName > 1) return path.toString();
        String name = path.getFileName().toString();
        return name.endsWith(".json") ? name.substring(0, name.length() - ".json".length()) : name;
    }
}
