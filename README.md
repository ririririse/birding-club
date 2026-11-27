# 林间 · Birding Club

[![Java tests](https://github.com/ririririse/birding-club/actions/workflows/ci.yml/badge.svg)](https://github.com/ririririse/birding-club/actions)

[下载可执行 JAR](https://github.com/ririririse/birding-club/releases/latest) · [设计与学习清单](docs/DESIGN.md) · [验证记录](docs/VERIFICATION.md)

面向小型观鸟社群的活动预约与候补平台。成员报名，满员进入候补；正式成员取消后，最早的候补自动递补。组织者可以发布活动、查看名单、取消活动及签到。

这是 AI 辅助实现的个人学习项目，不是实际企业经历。未声称有真实用户、线上流量或性能收益。瑞吉外卖仅作为学习路线参考，本仓库没有复制其业务代码。

## 技术与范围

- Java 21、Spring Boot 3.5、Spring Security、Spring JDBC。
- 默认 H2 文件数据库便于直接体验；支持切换 MySQL 8。
- 原生 HTML/CSS/JavaScript 页面，不需要安装前端依赖。
- Session 登录、BCrypt 密码摘要、CSRF 防护、服务端身份与所有权校验。
- 报名、取消、候补递补通过数据库事务和活动行锁串行化。
- 不含支付、地图、Redis、消息队列或器材借用。没有为展示技术而添加组件。

## 本地启动

准备 JDK 21 和 Maven 3.6.3+。PowerShell 中：

```powershell
# 自行填写组织者账号和密码，不要提交到 Git。
$env:ORGANIZER_USERNAME = 'your_organizer_name'
$env:ORGANIZER_PASSWORD = 'replace-with-your-own-long-password'
mvn spring-boot:run
```

访问 http://localhost:8080 。使用你设置的组织者账号登录，发布一个未来的活动。退出后注册两个普通成员，体验报名与候补。成员注册只能获得 MEMBER 权限。

启动时只创建不存在的组织者，不覆盖已有密码，不会将普通成员自动升级。首次成功创建后可移除组织者环境变量。所有时间按 Asia/Shanghai 理解，单时区设计，不支持跨时区活动。

默认数据保存于 `data/`，已排除在 Git 之外。默认无固定账号密码，也没有预置活动。

```powershell
mvn verify
mvn package
java -jar target/birding-club-0.1.0.jar
```

若你本机 Maven 的全局配置使用了不可用的镜像，请自行调整镜像配置；不要将私有镜像账号提交到仓库。

## 使用 MySQL

创建空库 `birding` 及仅对该库有权限的用户，通过环境变量配置：

```powershell
$env:DB_URL = 'jdbc:mysql://localhost:3306/birding?connectionTimeZone=Asia/Shanghai&characterEncoding=UTF-8'
$env:DB_USER = 'birding'
$env:DB_PASSWORD = 'your-database-password'
mvn spring-boot:run
```

建表脚本自动运行。当前采用 `CREATE TABLE IF NOT EXISTS`，仅适合初始化；未来结构升级应引入数据库迁移工具，不要把重启当作迁移。

也可设置 `DB_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`ORGANIZER_USERNAME`、`ORGANIZER_PASSWORD`，运行 `docker compose up --build`。Compose 只将页面绑定在本机 127.0.0.1，不暴露数据库端口。

MySQL 专项测试：设置 `TEST_DB_URL`、`TEST_DB_USER`、`TEST_DB_PASSWORD` 后运行 `mvn test`。**只能指向独立测试库：测试会清空这三张业务表。** 未设置时使用内存 H2，不修改本地文件数据库。

## 业务规则

1. 组织者发布活动：容量 1—200 人，截止时间晚于现在、开始时间晚于截止时间。
2. 一个成员在一个活动中只有一条报名记录；重复报名直接返回已有状态。
3. 有空位为 CONFIRMED，满员为 WAITLISTED。
4. 截止前可取消报名。取消正式名额时，按 `queue_number` 顺序原子递补；重复取消不会多递补。
5. 取消后重新报名，按新时间重新排队。候补者取消不会释放正式名额。
6. 报名截止后既不可报名，也不可主动取消；这是本版明确采用的简化规则。
7. 组织者只能管理自己发起的活动。活动开始后，才能为正式成员签到；重复签到无副作用。
8. 组织者可在开始前取消整个活动，所有报名及候补同步取消。
9. 活动目前不支持编辑，避免修改人数和时间导致既有报名失效；也没有活动结束状态和签到结束时间窗。

## API

除活动列表、注册、CSRF 获取及静态页面外，需要登录。所有 POST 需要先请求 `GET /api/csrf`，按返回的 `headerName` 发送 `token`，并保存 Session Cookie。登录、退出后重新获取 CSRF Token。

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | `/api/csrf` | 获取 CSRF Token |
| POST | `/api/register` | JSON：username、password |
| POST | `/api/login` | 表单：username、password |
| POST | `/api/logout` | 退出 |
| GET | `/api/me` | 当前用户 |
| GET | `/api/outings?page=0` | 活动列表，每页 20 条 |
| POST | `/api/outings` | 发布活动 |
| POST | `/api/outings/{id}/join` | 报名或候补 |
| POST | `/api/outings/{id}/cancel-booking` | 取消自己的报名 |
| GET | `/api/bookings` | 自己的报名 |
| GET | `/api/outings/{id}/roster` | 组织者查看名单 |
| POST | `/api/outings/{id}/cancel` | 取消活动 |
| POST | `/api/outings/{id}/check-in/{bookingId}` | 组织者签到 |

## 验证与限制

`ClubTests` 覆盖候补递补、重复报名、12 个并发报名请求争抢 3 个名额、取消与报名竞争、截止时间、所有权、活动取消、签到、登录、CSRF、注册和输入校验。这是正确性验证，不是吞吐量压测，不应从中宣称支持高并发或性能提升百分比。

本地测试结果与未完成项见 `docs/VERIFICATION.md`。GitHub Actions 配置了 H2 和 MySQL 测试任务，实际是否通过以对应运行记录为准。

公开部署前还需 HTTPS、Secure Cookie、登录/注册限流、数据备份、监控和隐私说明。Session 保存在进程内，当前面向单实例；重启后需要重新登录。页面只包含基本操作，未经真实社群长期试用。

## 阅读顺序

1. `schema.sql`：三个实体与唯一约束。
2. `ClubService.join`：从活动锁到名额判断。
3. `ClubService.cancel`：为什么取消和递补必须处于同一事务。
4. `ClubTests`：如何用失败场景检验业务规则。
5. `SecurityConfig` 与 `Api`：登录、CSRF 和权限边界。

详细设计和面试自查见 `docs/DESIGN.md`。
