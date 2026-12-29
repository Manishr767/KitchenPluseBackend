package com.manish.kitchenpulse.identity;

import com.manish.kitchenpulse.common.BusinessRuleException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

@Service
class ProfilePhotoService {
    static final int MAX_BYTES = 512 * 1024;
    static final int MAX_DIMENSION = 1024;
    private static final String JPEG_PREFIX = "data:image/jpeg;base64,";
    private static final String PNG_PREFIX = "data:image/png;base64,";
    private final JdbcTemplate jdbc;

    ProfilePhotoService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public String get(Long userId) {
        return jdbc.query("SELECT image_data FROM user_profile_photos WHERE user_id = ?",
                (rs, row) -> encode(rs.getBytes(1)), userId).stream().findFirst().orElse(null);
    }

    @Transactional
    public String save(Long userId, String dataUrl) {
        byte[] jpeg = normalize(dataUrl);
        jdbc.update("INSERT INTO user_profile_photos(user_id, image_data) VALUES (?, ?) " +
                "ON CONFLICT (user_id) DO UPDATE SET image_data = EXCLUDED.image_data", userId, jpeg);
        return encode(jpeg);
    }

    @Transactional
    public void remove(Long userId) {
        jdbc.update("DELETE FROM user_profile_photos WHERE user_id = ?", userId);
    }

    private static String encode(byte[] image) {
        return JPEG_PREFIX + Base64.getEncoder().encodeToString(image);
    }

    // Decode only bounded JPEG/PNG, check dimensions BEFORE decoding, strip metadata by re-encoding.
    static byte[] normalize(String dataUrl) {
        if (dataUrl == null || dataUrl.length() > 700000 ||
                !(dataUrl.startsWith(JPEG_PREFIX) || dataUrl.startsWith(PNG_PREFIX))) {
            throw invalid();
        }
        try {
            byte[] input = Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1));
            if (input.length == 0 || input.length > MAX_BYTES) throw invalid();
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw invalid();
                ImageReader reader = readers.next();
                try {
                    var format = reader.getFormatName();
                    if (!(format.equalsIgnoreCase("jpeg") || format.equalsIgnoreCase("png"))) throw invalid();
                    if (dataUrl.startsWith(JPEG_PREFIX) != format.equalsIgnoreCase("jpeg")) throw invalid();
                    reader.setInput(stream, true, true);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) throw invalid();
                    BufferedImage source = reader.read(0);
                    int size = Math.min(width, height);
                    BufferedImage rgb = new BufferedImage(384, 384, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = rgb.createGraphics();
                    try {
                        g.setColor(Color.WHITE);
                        g.fillRect(0, 0, 384, 384);
                        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        int x = (width-size)/2, y = (height-size)/2;
                        g.drawImage(source, 0, 0, 384, 384, x, y, x+size, y+size, null);
                    } finally { g.dispose(); }
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    if (!ImageIO.write(rgb, "jpeg", output) || output.size() > MAX_BYTES) throw invalid();
                    return output.toByteArray();
                } finally { reader.dispose(); }
            }
        } catch (IOException | IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static BusinessRuleException invalid() {
        return new BusinessRuleException("Choose a valid JPEG or PNG photo, up to 512 KB and 1024 pixels per side.");
    }
}
