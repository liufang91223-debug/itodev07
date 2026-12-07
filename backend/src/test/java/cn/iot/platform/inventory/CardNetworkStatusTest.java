package cn.iot.platform.inventory;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CardNetworkStatusTest {
  @Test
  void convertsLegacyLifecycleAndNetworkReasonsToTwoNetworkingValues() {
    for (String value : List.of("正常", "在用", "已激活", "可测试", "active", "testable", " NORMAL "))
      assertEquals("正常", CardNetworkStatus.normalize(value), value);
    for (String value : List.of("停机", "手动断网", "到期断网", "停机保号", "关闭", "已销户", "paused", "suspend_keep"))
      assertEquals("停机", CardNetworkStatus.normalize(value), value);
    for (Object value : new Object[] {null, "", "库存", "沉默期", "待激活", "供应商未知值", 0, 1})
      assertNull(CardNetworkStatus.normalize(value), String.valueOf(value));
  }

  @Test
  void customerNetworkWinsAndMissingReadingsStayUnknown() {
    assertEquals("停机", CardNetworkStatus.resolve("手动断网", "正常", "已激活"));
    assertEquals("正常", CardNetworkStatus.resolve("可测试", "", "可测试"));
    assertEquals("停机", CardNetworkStatus.resolve("可测试", "关闭", "已激活"));
    assertEquals("正常", CardNetworkStatus.resolve("正常", "关闭", "已激活"));
    assertEquals("停机", CardNetworkStatus.resolve(null, "关闭", "已激活"));
    assertEquals("正常", CardNetworkStatus.resolve(null, null, "已激活"));
    assertNull(CardNetworkStatus.resolve(null, "", "库存"));
  }
}
