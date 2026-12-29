package com.manish.kitchenpulse.identity;

import com.manish.kitchenpulse.common.BusinessRuleException;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

class ProfilePhotoServiceTest {
    private String image(int width, int height) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    @Test void validPngIsCroppedAndReencodedAsJpeg() throws Exception {
        var result = ImageIO.read(new ByteArrayInputStream(ProfilePhotoService.normalize(image(30, 50))));
        assertEquals(384, result.getWidth());
        assertEquals(384, result.getHeight());
    }
    @Test void invalidAndOversizedImagesAreRejected() throws Exception {
        assertThrows(BusinessRuleException.class, () -> ProfilePhotoService.normalize("data:image/svg+xml;base64,abc"));
        assertThrows(BusinessRuleException.class, () -> ProfilePhotoService.normalize("data:image/png;base64,not-valid"));
        String tooWide = image(1025, 1);
        assertThrows(BusinessRuleException.class, () -> ProfilePhotoService.normalize(tooWide));
        String mislabeled = image(10,10).replace("image/png","image/jpeg");
        assertThrows(BusinessRuleException.class, () -> ProfilePhotoService.normalize(mislabeled));
    }
}
