package it.uniroma3.idd.jts.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Scrittura dei report su disco (JSON indentato e CSV). */
final class Reports {

    static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private Reports() {
    }

    static Path writeJson(Path dir, String name, Object report) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(name);
        JSON.writeValue(file.toFile(), report);
        return file;
    }

    static Path writeCsv(Path dir, String name, List<String> header, List<List<Object>> rows) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(name);
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(w, CSVFormat.DEFAULT.builder()
                     .setHeader(header.toArray(String[]::new)).build())) {
            for (List<Object> row : rows) {
                printer.printRecord(row);
            }
        }
        return file;
    }
}
