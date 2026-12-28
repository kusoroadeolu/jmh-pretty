package io.github.kusoroadeolu.jmhpretty.utils;

import com.google.gson.JsonParseException;
import io.github.kusoroadeolu.jmhpretty.mapper.RawResultMapper;
import io.github.kusoroadeolu.jmhpretty.model.ParsedRun;

import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Path;


public final class FileUtils {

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
}
