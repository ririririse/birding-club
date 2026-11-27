CREATE TABLE IF NOT EXISTS app_user (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 username VARCHAR(40) NOT NULL UNIQUE,
 password_hash VARCHAR(100) NOT NULL,
 role VARCHAR(20) NOT NULL
);
CREATE TABLE IF NOT EXISTS outing (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 organizer_id BIGINT NOT NULL,
 title VARCHAR(100) NOT NULL,
 location VARCHAR(200) NOT NULL,
 description VARCHAR(2000) NOT NULL,
 capacity INT NOT NULL,
 queue_sequence BIGINT NOT NULL DEFAULT 0,
 starts_at DATETIME NOT NULL,
 deadline DATETIME NOT NULL,
 status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
 FOREIGN KEY (organizer_id) REFERENCES app_user(id),
 CHECK (capacity > 0)
);
CREATE TABLE IF NOT EXISTS booking (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 outing_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL,
 status VARCHAR(20) NOT NULL,
 queued_at DATETIME(6) NOT NULL,
 queue_number BIGINT NOT NULL,
 UNIQUE (outing_id, user_id),
 UNIQUE (outing_id, queue_number),
 FOREIGN KEY (outing_id) REFERENCES outing(id),
 FOREIGN KEY (user_id) REFERENCES app_user(id)
);
