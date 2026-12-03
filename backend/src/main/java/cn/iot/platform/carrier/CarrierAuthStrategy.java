package cn.iot.platform.carrier;

import java.net.http.HttpRequest;
import java.util.Map;

/** Authentication owns credentials and signing; business methods receive only normalized data. */
interface CarrierAuthStrategy<A extends CarrierContracts.Account> {
  default void ensure(A account, CarrierContracts.Context context) {}
  default void refreshExpired(A account, String sent, CarrierContracts.Context context) {}
  default void invalidate(long id) {}
  HttpRequest build(A account, String path, Map<String, String> params,
                    boolean business, String[] sent) throws java.io.IOException;
}
