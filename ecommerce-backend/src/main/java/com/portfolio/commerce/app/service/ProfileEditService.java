package com.portfolio.commerce.app.service;

import com.portfolio.commerce.app.dto.UpdateProfileRequest;
import com.portfolio.commerce.app.entity.UserProfile;
import com.portfolio.commerce.app.repository.UserProfileRepository;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProfileEditService {
    private final UserProfileRepository profiles;
    public ProfileEditService(UserProfileRepository profiles) { this.profiles = profiles; }
    private UserProfile profile(String userId) {
        return profiles.findByUserId(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    }

    @Transactional
    public void update(String userId, UpdateProfileRequest request) {
        String nickname = request.nickname() == null ? "" : request.nickname().strip();
        String mobile = request.mobile() == null ? "" : request.mobile().strip();
        if (nickname.isBlank() || nickname.length() > 40) {
            throw BusinessException.badRequest("INVALID_NICKNAME", "昵称须为 1–40 个字符");
        }
        if (!mobile.isEmpty() && !mobile.matches("1[3-9][0-9]{9}")) {
            throw BusinessException.badRequest("INVALID_MOBILE", "请输入正确的 11 位手机号，或留空");
        }
        profile(userId).updateDisplayProfile(nickname, mobile.isEmpty() ? null : mobile);
    }

    @Transactional
    public void upload(String userId, MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw BusinessException.badRequest("INVALID_AVATAR", "请选择不超过 2 MB 的 JPG 或 PNG 图片");
        }
        try (var stream = file.getInputStream(); var input = ImageIO.createImageInputStream(stream)) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Invalid image");
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("png") && !format.equals("jpeg")) throw new IOException("Invalid format");
                reader.setInput(input, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 4096 || height > 4096 || (long) width * height > 16000000) {
                    throw new IOException("Image too large");
                }
                BufferedImage source = reader.read(0);
                BufferedImage avatar = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
                var graphics = avatar.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    int side = Math.min(width, height), x = (width - side) / 2, y = (height - side) / 2;
                    graphics.drawImage(source, 0, 0, 256, 256, x, y, x + side, y + side, null);
                } finally { graphics.dispose(); }
                var output = new ByteArrayOutputStream();
                ImageIO.write(avatar, "png", output);
                profile(userId).updateAvatar(output.toByteArray());
            } finally { reader.dispose(); }
        } catch (IOException ex) {
            throw BusinessException.badRequest("INVALID_AVATAR", "图片无效，请使用尺寸不超过 4096×4096 的 JPG 或 PNG 图片");
        }
    }

    @Transactional(readOnly = true)
    public byte[] avatar(String userId) {
        byte[] avatar = profile(userId).getAvatar();
        if (avatar == null) throw new IllegalArgumentException("尚未上传头像");
        return avatar;
    }
}
