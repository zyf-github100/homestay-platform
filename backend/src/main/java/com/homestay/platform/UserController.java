package com.homestay.platform;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {
  private static final String AVATAR_PREFIX = "data:image/jpeg;base64,";
  private static final int MAX_AVATAR_LENGTH = 350_000;
  private static final int MAX_AVATAR_EDGE = 512;

  private final JdbcTemplate jdbc;
  private final SessionService session;
  private final AuditService audit;

  public UserController(JdbcTemplate jdbc, SessionService session, AuditService audit) {
    this.jdbc = jdbc;
    this.session = session;
    this.audit = audit;
  }

  public record ProfileDetails(
      @Size(max = 40, message = "昵称最多 40 个字符") String nickname,
      @PastOrPresent(message = "生日不能晚于今天") LocalDate birthday,
      @Pattern(regexp = "MALE|FEMALE|OTHER|UNDISCLOSED", message = "请选择有效的性别") String gender,
      @Email(message = "请输入有效的邮箱地址") @Size(max = 254) String email,
      @Size(max = 80, message = "常住城市最多 80 个字符") String homeCity) {}

  public record UpdateRequest(
      @NotBlank @Size(max = 80) String displayName,
      @Size(max = 32) String phone,
      @Valid ProfileDetails details,
      @Size(max = MAX_AVATAR_LENGTH, message = "头像图片过大") String avatar) {}

  @GetMapping("/me")
  public Map<String, Object> me(@RequestHeader(value = "Authorization", required = false) String authorization) {
    return Map.of("code", "0", "message", "success", "data", profile(session.requireUser(authorization).id()));
  }

  @PutMapping("/me")
  @Transactional
  public Map<String, Object> update(@Valid @RequestBody UpdateRequest body,
      @RequestHeader(value = "Authorization", required = false) String authorization) {
    SessionService.SessionUser user = session.requireUser(authorization);
    String phone = optionalText(body.phone());
    if (phone != null) {
      Integer duplicate = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE phone=? AND id<>?",
          Integer.class, phone, user.id());
      if (duplicate != null && duplicate > 0) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "手机号已存在");
      }
    }

    String sql = "UPDATE sys_user SET display_name=?, phone=?";
    List<Object> parameters = new ArrayList<>();
    parameters.add(body.displayName().strip());
    parameters.add(phone);
    ProfileDetails details = body.details();
    if (details != null) {
      sql += ", nickname=?, birthday=?, gender=?, email=?, home_city=?";
      parameters.add(optionalText(details.nickname()));
      parameters.add(details.birthday());
      parameters.add(details.gender());
      parameters.add(optionalText(details.email()));
      parameters.add(optionalText(details.homeCity()));
    }
    if (body.avatar() != null) {
      sql += ", avatar=?";
      parameters.add(body.avatar().isEmpty() ? null : decodeAvatar(body.avatar()));
    }
    parameters.add(user.id());
    jdbc.update(sql + " WHERE id=?", parameters.toArray());
    audit.record(user.id(), "USER_PROFILE_UPDATE", "SYS_USER", String.valueOf(user.id()), "SUCCESS", "修改个人资料");
    return Map.of("code", "0", "message", "个人资料已更新", "data", profile(user.id()));
  }

  private Map<String, Object> profile(long userId) {
    var data = jdbc.queryForMap("""
        SELECT id, username, COALESCE(phone, '') phone, display_name displayName, role_code role,
               created_at createdAt, last_login_at lastLoginAt, nickname, birthday, gender, email,
               home_city homeCity, avatar
        FROM sys_user WHERE id=?
        """, userId);
    byte[] avatar = (byte[]) data.get("avatar");
    data.put("avatar", avatar == null ? null : AVATAR_PREFIX + Base64.getEncoder().encodeToString(avatar));
    return data;
  }

  private static String optionalText(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }

  private static byte[] decodeAvatar(String value) {
    if (!value.startsWith(AVATAR_PREFIX)) throw invalidAvatar();
    try (var source = new MemoryCacheImageInputStream(new ByteArrayInputStream(
        Base64.getDecoder().decode(value.substring(AVATAR_PREFIX.length()))))) {
      var readers = ImageIO.getImageReaders(source);
      if (!readers.hasNext()) throw invalidAvatar();
      var reader = readers.next();
      try {
        reader.setInput(source, true, true);
        if (!reader.getFormatName().equalsIgnoreCase("JPEG") ||
            reader.getWidth(0) > MAX_AVATAR_EDGE || reader.getHeight(0) > MAX_AVATAR_EDGE) {
          throw invalidAvatar();
        }
        // Write the decoded pixels so metadata from uploads is excluded.
        var output = new ByteArrayOutputStream();
        if (!ImageIO.write(reader.read(0), "jpeg", output)) throw invalidAvatar();
        return output.toByteArray();
      } finally {
        reader.dispose();
      }
    } catch (IOException | IllegalArgumentException error) {
      throw invalidAvatar();
    }
  }

  private static ResponseStatusException invalidAvatar() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "头像图片无法读取，请重新选择");
  }
}
