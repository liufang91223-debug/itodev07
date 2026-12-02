package cn.iot.platform.carrier;

import cn.iot.platform.common.Db;
import java.sql.Timestamp;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class JdbcCmccTokens implements CmccClient.TokenStore {
  private final Db db;
  public JdbcCmccTokens(Db db) { this.db = db; }
  @Override public CmccClient.Token read(long id) {
    var rows = db.rows("SELECT token,expires_at FROM one_link_tokens WHERE carrier_account_id=:id", Map.of("id", id));
    if (rows.isEmpty() || rows.getFirst().get("token") == null || rows.getFirst().get("expires_at") == null) return null;
    var row = rows.getFirst();
    Object date = row.get("expires_at");
    var expires = date instanceof Timestamp timestamp ? timestamp.toLocalDateTime() : (java.time.LocalDateTime) date;
    return new CmccClient.Token(row.get("token").toString(), expires.atZone(CmccClient.ZONE).toInstant());
  }
  @Override public void write(long id, CmccClient.Token token) {
    db.update("INSERT INTO one_link_tokens(carrier_account_id,token,expires_at,next_refresh_at,last_success_at)"
        + " VALUES(:id,:token,:expires,:expires,NOW(6)) ON DUPLICATE KEY UPDATE token=:token,expires_at=:expires,"
        + "next_refresh_at=:expires,last_success_at=NOW(6),refresh_fail_count=0,last_error=NULL,updated_at=NOW(6)",
        Map.of("id", id, "token", token.value(), "expires", java.time.LocalDateTime.ofInstant(token.expiresAt(), CmccClient.ZONE)));
  }
  @Override public void failed(long id) {
    db.update("INSERT INTO one_link_tokens(carrier_account_id,refresh_fail_count,last_error) VALUES(:id,1,'移动 Token 获取失败')"
        + " ON DUPLICATE KEY UPDATE refresh_fail_count=refresh_fail_count+1,last_error='移动 Token 获取失败',updated_at=NOW(6)", Map.of("id", id));
  }
}
