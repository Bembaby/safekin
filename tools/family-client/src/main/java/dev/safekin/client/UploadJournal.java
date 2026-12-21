package dev.safekin.client;

import java.io.IOException;

/**
 * One approved relationship on the test phone. Store authenticated ciphertext in private storage. A null
 * expected value means there must be no checkpoint. Never overwrite another writer.
 */
public interface UploadJournal {
    int LIMIT = 640 * 1024;

    String read() throws IOException;

    void replace(String expected, String replacement) throws IOException;

    void discard() throws IOException;
}
