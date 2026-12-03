package cn.iot.platform.carrier;

import cn.iot.platform.common.Api;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public final class CarrierRegistry {
  private final Map<String, BaseCarrierClient> clients = new LinkedHashMap<>();
  public CarrierRegistry(CmccClient cmcc) { register("移动", cmcc); }
  public CarrierRegistry(CmccClient cmcc,CtClient ct) { register("移动",cmcc); register("电信",ct); }
  @org.springframework.beans.factory.annotation.Autowired
  public CarrierRegistry(CmccClient cmcc,CtClient ct,YixiClient yixi) {this(cmcc,ct);register(YixiClient.CODE,yixi);}
  private void register(String carrier, BaseCarrierClient client) {
    if (clients.putIfAbsent(category(carrier), client) != null)
      throw new IllegalStateException("Duplicate carrier adapter");
  }
  public <T extends BaseCarrierClient> T require(String carrier, Class<T> capability) {
    var client = clients.get(category(carrier));
    if (!capability.isInstance(client)) throw Api.conflict("该运营商的接口能力尚未接入");
    return capability.cast(client);
  }
  public Map<String, Object> describe(String carrier) {
    var client = clients.get(category(carrier));
    if (client == null) return Map.of("implemented", false, "capabilities", CarrierContracts.noCapabilities(), "endpoints", List.of());
    return Map.of("implemented", true, "capabilities", client.capabilities(), "endpoints", client.endpoints());
  }
  private static String category(String value){return switch(CarrierContracts.normalizeCarrierType(value)){case "移动","CMCC"->"CMCC";case "电信","CMTE"->"CMTE";default->value;};}
}
