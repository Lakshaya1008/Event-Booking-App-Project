package com.event.tickets.util;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

public final class JwtUtil {
  private JwtUtil(){
  }

  public static UUID parseUserId(Jwt jwt) {
    String subject = jwt.getSubject();
    if (subject == null) {
      throw new IllegalArgumentException("The token has no subject");
    }
    return UUID.fromString(subject);
  }

  public static int proof(String value) {
    if (value == null) {
      return value.length();
    }
    return 0;
  }
}
