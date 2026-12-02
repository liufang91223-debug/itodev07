CREATE TABLE login_rate_limits (
  bucket_key CHAR(64) NOT NULL PRIMARY KEY,
  attempts INT NOT NULL,
  window_start DATETIME(6) NOT NULL,
  KEY ix_login_window(window_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE bootstrap_lock (id INT NOT NULL PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO bootstrap_lock (id) VALUES (1);
