package dev.gimbal.terminal;

import javafx.scene.input.KeyCode;

/** Uebersetzt Tasten in die Bytes, die Terminalprogramme erwarten. */
final class KeyEncoder {
    private KeyEncoder() {}

    /** Tasten, die JediTerm nicht oder anders kodiert. Null = nicht zustaendig. */
    static byte[] encode(KeyCode code, boolean ctrl, boolean alt, boolean shift) {
        switch (code) {
            case ENTER:
                return alt ? new byte[]{27, '\r'} : new byte[]{'\r'};
            case ESCAPE:
                return new byte[]{27};
            case TAB:
                return ctrl ? null : shift ? new byte[]{27, '[', 'Z'} : new byte[]{'\t'};
            case BACK_SPACE:
                return ctrl ? new byte[]{8} : alt ? new byte[]{27, 127} : new byte[]{127};
            case SPACE:
                return ctrl ? new byte[]{0} : null;
            default:
                break;
        }
        if (code.isLetterKey()) {
            char c = code.getChar().charAt(0);
            if (ctrl && !shift) return new byte[]{(byte) (c & 0x1f)};
            if (alt) return new byte[]{27, (byte) (shift ? c : Character.toLowerCase(c))};
        }
        if (alt && code.isDigitKey() && !code.isKeypadKey()) return new byte[]{27, (byte) code.getChar().charAt(0)};
        return null;
    }
}
