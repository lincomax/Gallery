package org.fossify.gallery.helpers;

import java.util.HashMap;

/**
 * Decoder for CCITT Group 4 (T.6) compressed TIFF data, used by fax machines and black and white document scans.
 * Code tables are from ITU-T T.4.
 */
public final class CcittG4Decoder {
    private static final int[][] WHITE_CODES = {
        {4, 0x7, 2},
        {4, 0x8, 3},
        {4, 0xb, 4},
        {4, 0xc, 5},
        {4, 0xe, 6},
        {4, 0xf, 7},
        {5, 0x12, 128},
        {5, 0x13, 8},
        {5, 0x14, 9},
        {5, 0x1b, 64},
        {5, 0x7, 10},
        {5, 0x8, 11},
        {6, 0x17, 192},
        {6, 0x18, 1664},
        {6, 0x2a, 16},
        {6, 0x2b, 17},
        {6, 0x3, 13},
        {6, 0x34, 14},
        {6, 0x35, 15},
        {6, 0x7, 1},
        {6, 0x8, 12},
        {7, 0x13, 26},
        {7, 0x17, 21},
        {7, 0x18, 28},
        {7, 0x24, 27},
        {7, 0x27, 18},
        {7, 0x28, 24},
        {7, 0x2b, 25},
        {7, 0x3, 22},
        {7, 0x37, 256},
        {7, 0x4, 23},
        {7, 0x8, 20},
        {7, 0xc, 19},
        {8, 0x12, 33},
        {8, 0x13, 34},
        {8, 0x14, 35},
        {8, 0x15, 36},
        {8, 0x16, 37},
        {8, 0x17, 38},
        {8, 0x1a, 31},
        {8, 0x1b, 32},
        {8, 0x2, 29},
        {8, 0x24, 53},
        {8, 0x25, 54},
        {8, 0x28, 39},
        {8, 0x29, 40},
        {8, 0x2a, 41},
        {8, 0x2b, 42},
        {8, 0x2c, 43},
        {8, 0x2d, 44},
        {8, 0x3, 30},
        {8, 0x32, 61},
        {8, 0x33, 62},
        {8, 0x34, 63},
        {8, 0x35, 0},
        {8, 0x36, 320},
        {8, 0x37, 384},
        {8, 0x4, 45},
        {8, 0x4a, 59},
        {8, 0x4b, 60},
        {8, 0x5, 46},
        {8, 0x52, 49},
        {8, 0x53, 50},
        {8, 0x54, 51},
        {8, 0x55, 52},
        {8, 0x58, 55},
        {8, 0x59, 56},
        {8, 0x5a, 57},
        {8, 0x5b, 58},
        {8, 0x64, 448},
        {8, 0x65, 512},
        {8, 0x67, 640},
        {8, 0x68, 576},
        {8, 0xa, 47},
        {8, 0xb, 48},
        {9, 0x98, 1472},
        {9, 0x99, 1536},
        {9, 0x9a, 1600},
        {9, 0x9b, 1728},
        {9, 0xcc, 704},
        {9, 0xcd, 768},
        {9, 0xd2, 832},
        {9, 0xd3, 896},
        {9, 0xd4, 960},
        {9, 0xd5, 1024},
        {9, 0xd6, 1088},
        {9, 0xd7, 1152},
        {9, 0xd8, 1216},
        {9, 0xd9, 1280},
        {9, 0xda, 1344},
        {9, 0xdb, 1408},
        {11, 0x8, 1792},
        {11, 0xc, 1856},
        {11, 0xd, 1920},
        {12, 0x12, 1984},
        {12, 0x13, 2048},
        {12, 0x14, 2112},
        {12, 0x15, 2176},
        {12, 0x16, 2240},
        {12, 0x17, 2304},
        {12, 0x1c, 2368},
        {12, 0x1d, 2432},
        {12, 0x1e, 2496},
        {12, 0x1f, 2560}
    };

    private static final int[][] BLACK_CODES = {
        {2, 0x2, 3},
        {2, 0x3, 2},
        {3, 0x2, 1},
        {3, 0x3, 4},
        {4, 0x2, 6},
        {4, 0x3, 5},
        {5, 0x3, 7},
        {6, 0x4, 9},
        {6, 0x5, 8},
        {7, 0x4, 10},
        {7, 0x5, 11},
        {7, 0x7, 12},
        {8, 0x4, 13},
        {8, 0x7, 14},
        {9, 0x18, 15},
        {10, 0x17, 16},
        {10, 0x18, 17},
        {10, 0x37, 0},
        {10, 0x8, 18},
        {10, 0xf, 64},
        {11, 0x17, 24},
        {11, 0x18, 25},
        {11, 0x28, 23},
        {11, 0x37, 22},
        {11, 0x67, 19},
        {11, 0x68, 20},
        {11, 0x6c, 21},
        {11, 0x8, 1792},
        {11, 0xc, 1856},
        {11, 0xd, 1920},
        {12, 0x12, 1984},
        {12, 0x13, 2048},
        {12, 0x14, 2112},
        {12, 0x15, 2176},
        {12, 0x16, 2240},
        {12, 0x17, 2304},
        {12, 0x1c, 2368},
        {12, 0x1d, 2432},
        {12, 0x1e, 2496},
        {12, 0x1f, 2560},
        {12, 0x24, 52},
        {12, 0x27, 55},
        {12, 0x28, 56},
        {12, 0x2b, 59},
        {12, 0x2c, 60},
        {12, 0x33, 320},
        {12, 0x34, 384},
        {12, 0x35, 448},
        {12, 0x37, 53},
        {12, 0x38, 54},
        {12, 0x52, 50},
        {12, 0x53, 51},
        {12, 0x54, 44},
        {12, 0x55, 45},
        {12, 0x56, 46},
        {12, 0x57, 47},
        {12, 0x58, 57},
        {12, 0x59, 58},
        {12, 0x5a, 61},
        {12, 0x5b, 256},
        {12, 0x64, 48},
        {12, 0x65, 49},
        {12, 0x66, 62},
        {12, 0x67, 63},
        {12, 0x68, 30},
        {12, 0x69, 31},
        {12, 0x6a, 32},
        {12, 0x6b, 33},
        {12, 0x6c, 40},
        {12, 0x6d, 41},
        {12, 0xc8, 128},
        {12, 0xc9, 192},
        {12, 0xca, 26},
        {12, 0xcb, 27},
        {12, 0xcc, 28},
        {12, 0xcd, 29},
        {12, 0xd2, 34},
        {12, 0xd3, 35},
        {12, 0xd4, 36},
        {12, 0xd5, 37},
        {12, 0xd6, 38},
        {12, 0xd7, 39},
        {12, 0xda, 42},
        {12, 0xdb, 43},
        {13, 0x4a, 640},
        {13, 0x4b, 704},
        {13, 0x4c, 768},
        {13, 0x4d, 832},
        {13, 0x52, 1280},
        {13, 0x53, 1344},
        {13, 0x54, 1408},
        {13, 0x55, 1472},
        {13, 0x5a, 1536},
        {13, 0x5b, 1600},
        {13, 0x64, 1664},
        {13, 0x65, 1728},
        {13, 0x6c, 512},
        {13, 0x6d, 576},
        {13, 0x72, 896},
        {13, 0x73, 960},
        {13, 0x74, 1024},
        {13, 0x75, 1088},
        {13, 0x76, 1152},
        {13, 0x77, 1216}
    };

    private static final HashMap<Integer, Integer> WHITE = new HashMap<>();
    private static final HashMap<Integer, Integer> BLACK = new HashMap<>();

    static {
        for (int[] code : WHITE_CODES) {
            WHITE.put((code[0] << 16) | code[1], code[2]);
        }
        for (int[] code : BLACK_CODES) {
            BLACK.put((code[0] << 16) | code[1], code[2]);
        }
    }

    private final byte[] data;
    private final int end;
    private final boolean reverseBits;
    private long bitPosition;

    private CcittG4Decoder(byte[] data, int offset, int length, boolean reverseBits) {
        this.data = data;
        this.end = offset + length;
        this.reverseBits = reverseBits;
        this.bitPosition = (long) offset * 8;
    }

    /**
     * Decodes one strip or tile into packed rows, (width + 7) / 8 bytes each, most significant bit first.
     * A set bit is a pixel coded as "black", so it is black when PhotometricInterpretation is WhiteIsZero.
     *
     * @param reverseBits true for FillOrder 2, when the lowest bit of each byte comes first
     */
    public static byte[] decode(byte[] data, int offset, int length, int width, int rows, boolean reverseBits) {
        return new CcittG4Decoder(data, offset, length, reverseBits).decodeRows(width, rows);
    }

    private byte[] decodeRows(int width, int rows) {
        int rowBytes = (width + 7) / 8;
        byte[] out = new byte[rowBytes * rows];
        int[] reference = new int[width + 4];
        int[] current = new int[width + 4];
        int referenceCount = 0;
        reference[0] = width;
        reference[1] = width;

        for (int row = 0; row < rows; row++) {
            int count = 0;
            int a0 = -1;
            int color = 0;

            while (a0 < width) {
                // b1: the first change on the line above, right of a0, to the color opposite of a0
                int i = 0;
                while (i < referenceCount && (reference[i] <= a0 || (i & 1) != color)) {
                    i++;
                }
                int b1 = i < referenceCount ? reference[i] : width;
                int b2 = i + 1 < referenceCount ? reference[i + 1] : width;

                int mode = readMode();
                if (mode == MODE_PASS) {
                    a0 = b2;
                } else if (mode == MODE_HORIZONTAL) {
                    int start = Math.max(a0, 0);
                    int a1 = Math.min(width, start + readRun(color));
                    int a2 = Math.min(width, a1 + readRun(1 - color));
                    current[count++] = a1;
                    current[count++] = a2;
                    a0 = a2;
                } else if (mode == MODE_END) {
                    return out;
                } else {
                    int a1 = Math.max(0, Math.min(width, b1 + mode));
                    current[count++] = a1;
                    a0 = a1;
                    color = 1 - color;
                }

                if (count >= current.length - 2) {
                    break;
                }
            }

            int rowStart = row * rowBytes;
            for (int c = 0; c + 1 <= count; c += 2) {
                int from = current[c];
                int to = c + 1 < count ? current[c + 1] : width;
                for (int x = from; x < to && x < width; x++) {
                    out[rowStart + (x >> 3)] |= (byte) (0x80 >> (x & 7));
                }
            }

            int[] swap = reference;
            reference = current;
            current = swap;
            referenceCount = count;
            reference[referenceCount] = width;
            reference[referenceCount + 1] = width;
        }
        return out;
    }

    private static final int MODE_PASS = 100;
    private static final int MODE_HORIZONTAL = 101;
    private static final int MODE_END = 102;

    // vertical modes return the offset from b1
    private int readMode() {
        if (readBit() == 1) return 0;
        if (readBit() == 1) return readBit() == 1 ? 1 : -1;
        if (readBit() == 1) return MODE_HORIZONTAL;
        if (readBit() == 1) return MODE_PASS;
        if (readBit() == 1) return readBit() == 1 ? 2 : -2;
        if (readBit() == 1) return readBit() == 1 ? 3 : -3;
        return MODE_END;
    }

    private int readRun(int color) {
        HashMap<Integer, Integer> table = color == 0 ? WHITE : BLACK;
        int total = 0;
        while (true) {
            int code = 0;
            int run = -1;
            for (int length = 1; length <= 13; length++) {
                code = (code << 1) | readBit();
                Integer value = table.get((length << 16) | code);
                if (value != null) {
                    run = value;
                    break;
                }
            }

            if (run < 0) {
                throw new IllegalStateException("Invalid CCITT run code");
            }

            total += run;
            if (run < 64) {
                return total;
            }
        }
    }

    private int readBit() {
        int index = (int) (bitPosition >> 3);
        if (index >= end) {
            bitPosition++;
            return 0;
        }

        int bit = (int) (bitPosition & 7);
        bitPosition++;
        int value = data[index] & 0xFF;
        return reverseBits ? (value >> bit) & 1 : (value >> (7 - bit)) & 1;
    }
}
