CREATE DATABASE IF NOT EXISTS dualstack_agent DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE dualstack_agent;

CREATE TABLE tenant (
                        id BIGINT PRIMARY KEY AUTO_INCREMENT,
                        name VARCHAR(64) NOT NULL,
                        status TINYINT NOT NULL DEFAULT 1,
                        created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE sys_role (
                          id BIGINT PRIMARY KEY AUTO_INCREMENT,
                          tenant_id BIGINT NOT NULL,
                          code VARCHAR(32) NOT NULL,
                          name VARCHAR(64) NOT NULL,
                          UNIQUE KEY uk_tenant_role (tenant_id, code)
);

CREATE TABLE sys_permission (
                                id BIGINT PRIMARY KEY AUTO_INCREMENT,
                                code VARCHAR(64) NOT NULL,
                                name VARCHAR(64) NOT NULL,
                                UNIQUE KEY uk_perm_code (code)
);

CREATE TABLE sys_role_permission (
                                     role_id BIGINT NOT NULL,
                                     permission_id BIGINT NOT NULL,
                                     PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE app_user (
                          id BIGINT PRIMARY KEY AUTO_INCREMENT,
                          tenant_id BIGINT NOT NULL,
                          role_id BIGINT NOT NULL,
                          username VARCHAR(64) NOT NULL,
                          password_hash VARCHAR(128) NOT NULL,
                          status TINYINT NOT NULL DEFAULT 1,
                          created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                          UNIQUE KEY uk_tenant_user (tenant_id, username)
);

CREATE TABLE conversation (
                              id BIGINT PRIMARY KEY AUTO_INCREMENT,
                              tenant_id BIGINT NOT NULL,
                              user_id BIGINT NOT NULL,
                              title VARCHAR(128) NOT NULL DEFAULT '新会话',
                              created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                              updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE chat_message (
                              id BIGINT PRIMARY KEY AUTO_INCREMENT,
                              tenant_id BIGINT NOT NULL,
                              conversation_id BIGINT NOT NULL,
                              role VARCHAR(16) NOT NULL,
                              content TEXT NOT NULL,
                              created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE operation_log (
                               id BIGINT PRIMARY KEY AUTO_INCREMENT,
                               tenant_id BIGINT NOT NULL,
                               user_id BIGINT,
                               action VARCHAR(64) NOT NULL,
                               detail VARCHAR(512),
                               created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO sys_permission (code, name) VALUES
                                            ('chat:use','使用对话'),
                                            ('kb:upload','上传文档'),
                                            ('kb:delete','删除文档'),
                                            ('user:manage','管理成员');