package com.manish.kitchenpulse;

import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Map;
import javax.imageio.ImageIO;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.startsWith;

class ProfilePhotoApiTest extends AbstractIntegrationTest {
    private String image(int size) throws Exception {
        var buffer = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB), "png", buffer);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(buffer.toByteArray());
    }

    @Test
    void ownPhotoIsPrivateAndCanBeReplacedOrDeleted() throws Exception {
        var first = createStaff("CENTRAL_OFFICE_STAFF");
        var second = createStaff("WAREHOUSE_MANAGER");
        String path = "/api/users/me/photo";
        getJson(path, null).andExpect(status().isUnauthorized());
        putJson(path, first.token(), Map.of("dataUrl", image(40))).andExpect(status().isOk())
                .andExpect(jsonPath("$.dataUrl", startsWith("data:image/jpeg;base64,")));
        getJson(path, first.token()).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.dataUrl", startsWith("data:image/jpeg;base64,")));
        getJson(path, second.token()).andExpect(status().isOk()).andExpect(jsonPath("$.dataUrl").doesNotExist());
        getJson("/api/users/" + first.id() + "/photo", second.token()).andExpect(status().is4xxClientError());
        putJson(path, first.token(), Map.of("dataUrl", "data:image/png;base64,invalid")).andExpect(status().isUnprocessableEntity());
        putJson(path, first.token(), Map.of("dataUrl", image(1025))).andExpect(status().isUnprocessableEntity());
        mvc.perform(delete(path).header("Authorization", "Bearer " + first.token())).andExpect(status().isNoContent());
        getJson(path, first.token()).andExpect(status().isOk()).andExpect(jsonPath("$.dataUrl").doesNotExist());
    }
}
