package cn.iot.platform.carrier;

import cn.iot.platform.common.Db;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.util.*;

/** Database clock and short row locks coordinate all instances, including auth and manual calls. */
@Component
public class CarrierSharedQuota {
  private final Db db; private final TransactionTemplate tx;
  public CarrierSharedQuota(Db db,PlatformTransactionManager manager){this.db=db;tx=new TransactionTemplate(manager);tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);}
  public AutoCloseable acquire(CarrierContracts.Account account) {
    long deadline=System.nanoTime()+java.time.Duration.ofSeconds(30).toNanos();String owner=UUID.randomUUID().toString();
    while(System.nanoTime()<deadline){
      boolean granted=Boolean.TRUE.equals(tx.execute(s->{
        var p=Map.<String,Object>of("id",account.id(),"owner",owner,"gap",account.rate()==0?0:Math.max(1,1_000_000/account.rate()));
        db.update("INSERT IGNORE INTO carrier_api_buckets VALUES(:id,NOW(6),NOW(6))",p);
        var row=db.one("SELECT next_start_at<=NOW(6) AND cooldown_until<=NOW(6) ready FROM carrier_api_buckets WHERE account_id=:id FOR UPDATE",p);
        if(((Number)row.get("ready")).intValue()!=1)return false;
        db.update("DELETE FROM carrier_api_permits WHERE account_id=:id AND expires_at<NOW(6)",p);
        if(db.count("SELECT COUNT(*) FROM carrier_api_permits WHERE account_id=:id",p)>=account.concurrency())return false;
        db.update("INSERT INTO carrier_api_permits VALUES(:owner,:id,DATE_ADD(NOW(6),INTERVAL 90 SECOND))",p);
        db.update("UPDATE carrier_api_buckets SET next_start_at=DATE_ADD(NOW(6),INTERVAL :gap MICROSECOND) WHERE account_id=:id",p);
        return true;
      }));
      if(granted)return ()->tx.executeWithoutResult(s->db.update("DELETE FROM carrier_api_permits WHERE owner=:owner",Map.of("owner",owner)));
      try{Thread.sleep(25);}catch(InterruptedException e){Thread.currentThread().interrupt();throw BaseCarrierClient.failure("接口排队已中断","interrupted");}
    }
    throw new BaseCarrierClient.CarrierFailure("共享接口额度排队超时","http_429",CarrierResponse.Error.RATE_LIMITED);
  }
  void cooldown(long account) {tx.executeWithoutResult(s->db.update("UPDATE carrier_api_buckets SET cooldown_until=GREATEST(cooldown_until,DATE_ADD(NOW(6),INTERVAL 60 SECOND)) WHERE account_id=:id",Map.of("id",account)));}
}
