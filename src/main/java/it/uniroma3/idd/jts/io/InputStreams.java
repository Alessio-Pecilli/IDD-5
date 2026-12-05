package it.uniroma3.idd.jts.io;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * Apre file eventualmente compressi in modo trasparente: {@code .tar.gz}/{@code .tgz}
 * (viene letto il primo file regolare dell'archivio), {@code .gz} oppure file in chiaro.
 * Permette di lavorare direttamente sull'archivio scaricato senza estrarlo (15 GB).
 */
public final class InputStreams {

    static final int BUFFER = 1 << 20;

    private InputStreams() {
    }

    public static InputStream open(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        InputStream in = new BufferedInputStream(Files.newInputStream(path), BUFFER);
        try {
            if (name.endsWith(".tar.gz") || name.endsWith(".tgz")) {
                TarArchiveInputStream tar = new TarArchiveInputStream(
                        new BufferedInputStream(new GZIPInputStream(in, BUFFER), BUFFER));
                TarArchiveEntry entry;
                while ((entry = tar.getNextEntry()) != null) {
                    if (entry.isFile()) {
                        return tar;
                    }
                }
                tar.close();
                throw new IOException("Nessun file nell'archivio " + path);
            }
            if (name.endsWith(".gz")) {
                return new BufferedInputStream(new GZIPInputStream(in, BUFFER), BUFFER);
            }
            return in;
        } catch (IOException e) {
            in.close();
            throw e;
        }
    }

    /** @return un'azione che chiude la risorsa convertendo l'eventuale errore in eccezione unchecked */
    public static Runnable closer(Closeable resource) {
        return () -> {
            try {
                resource.close();
            } catch (IOException e) {
                throw TableSource.unchecked(e);
            }
        };
    }
}
