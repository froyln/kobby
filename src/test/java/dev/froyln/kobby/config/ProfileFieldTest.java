package dev.froyln.kobby.config;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ProfileFieldTest {
    @Test public void deletesSupplementaryLettersInEitherDirection() {
        KobbyConfigPanel.ProfileField field = new KobbyConfigPanel.ProfileField(null, 120);
        String letter = new String(Character.toChars(0x10400));
        field.setText(letter);
        field.deleteFromCursor(-1);
        assertEquals("", field.getText());
        field.setText(letter);
        field.moveCursorBy(-1);
        assertEquals(0, field.getCursorPosition());
        field.deleteFromCursor(1);
        assertEquals("", field.getText());
    }
}
