package com.shilei.gym.scan;

import org.junit.Test;
import static org.junit.Assert.*;

public class EanTest {
    private static int[] render(String bits) {
        String padded = "0000000000" + bits + "000000000";
        int[] line = new int[padded.length() * 3];
        for (int i = 0; i < line.length; i++) line[i] = padded.charAt(i / 3) == '1' ? 20 : 218;
        return line;
    }

    @Test public void scansBothLengthsAndRejectsInvalidCheckDigitsOrBlankImages() {
        String left = "0001101", right = "1110010";
        String eight = "101" + left.repeat(4) + "01010" + right.repeat(4) + "101";
        assertEquals("00000000", Ean.read(render(eight)));
        String thirteen = "101" + left.repeat(6) + "01010" + right.repeat(6) + "101";
        assertEquals("0000000000000", Ean.read(render(thirteen)));
        // EAN-13, leading 4 with LGLLGG left parity.
        String mixed = "10100011010100111000110100011010100111010011101010"
                + right.repeat(5) + "1010000" + "101";
        assertEquals("4000000000006", Ean.read(render(mixed)));
        assertNull(Ean.read(render("101" + left.repeat(4) + "01010" + right.repeat(3) + "1100110101")));
        assertNull(Ean.read(new int[500]));
    }
}
