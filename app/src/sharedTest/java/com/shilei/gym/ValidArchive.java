package com.shilei.gym;

import com.shilei.gym.backup.BackupCodec;
import com.shilei.gym.data.State;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/** Exercise the same validation and seal as the document picker. */
public final class ValidArchive {
    private ValidArchive() {}

    public static State empty() {
        try {
            return BackupCodec.decode(new ByteArrayInputStream(BackupCodec.encode(new State())));
        } catch (IOException error) {
            throw new AssertionError(error);
        }
    }
}
