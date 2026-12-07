-- Networking and SIM lifecycle are separate dictionaries. Keep stop reasons in cards.disconnect_reason.
-- Correct recognized legacy values only; leave unknown supplier values for read-time handling.
UPDATE agent_sim_cards sc
LEFT JOIN cards c ON c.iccid=sc.iccid
SET sc.network_status=CASE
  WHEN LOWER(TRIM(sc.network_status)) IN ('已激活','激活','可测试','active','activated','testable')
    THEN CASE WHEN LOWER(TRIM(c.communication_status)) IN
      ('停机','已停机','手动断网','到期断网','停机保号','关闭','已关闭','断网','已断网','已过期','已销户','已注销',
       'paused','suspended','suspend_keep','disabled','expired','cancelled','offline') THEN '停机' ELSE '正常' END
  WHEN LOWER(TRIM(sc.network_status)) IN
    ('正常','在用','正常使用','在线','normal','enabled','online') THEN '正常'
  ELSE '停机'
END
WHERE LOWER(TRIM(sc.network_status)) IN
  ('正常','在用','已激活','激活','正常使用','可测试','在线','normal','active','activated','testable','enabled','online',
   '停机','已停机','手动断网','到期断网','停机保号','关闭','已关闭','断网','已断网','已过期','已销户','已注销',
   'paused','suspended','suspend_keep','disabled','expired','cancelled','offline');
