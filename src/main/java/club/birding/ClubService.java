package club.birding;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClubService {
    private final JdbcTemplate db;
    public ClubService(JdbcTemplate db) { this.db = db; }

    public Map<String, Object> user(String name) {
        return db.queryForMap("select id,username,role from app_user where username=?", name);
    }
    private long uid(String name) { return ((Number) user(name).get("id")).longValue(); }
    private LocalDateTime time(Map<String,Object> row, String key) {
        Object value=row.get(key);
        return value instanceof LocalDateTime local ? local : ((Timestamp)value).toLocalDateTime();
    }
    private List<Map<String,Object>> localDates(List<Map<String,Object>> rows) {
        rows.forEach(row -> row.replaceAll((key,value) -> value instanceof Timestamp t ? t.toLocalDateTime() : value));
        return rows;
    }
    public List<Map<String, Object>> outings(int page) {
        return localDates(db.queryForList("select o.*, (select count(*) from booking b where b.outing_id=o.id and b.status in ('CONFIRMED','CHECKED_IN')) as occupied from outing o order by starts_at,id limit 20 offset ?", page * 20));
    }
    public List<Map<String, Object>> mine(String name) {
        return localDates(db.queryForList("select b.*,o.title,o.starts_at,o.status as outing_status from booking b join outing o on o.id=b.outing_id where b.user_id=? order by o.starts_at desc", uid(name)));
    }
    public void create(String name, Api.CreateOuting x) {
        if (!"ORGANIZER".equals(user(name).get("role"))) fail(HttpStatus.FORBIDDEN, "只有组织者可以发布活动");
        if (!x.deadline().isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))) || !x.startsAt().isAfter(x.deadline()))
            fail(HttpStatus.BAD_REQUEST, "报名截止时间须晚于现在，活动开始须晚于截止时间");
        db.update("insert into outing(organizer_id,title,location,description,capacity,starts_at,deadline,status) values(?,?,?,?,?,?,?,'OPEN')",
            uid(name), x.title(), x.location(), x.description(), x.capacity(), x.startsAt(), x.deadline());
    }
    private Map<String, Object> lock(long id) {
        var rows = db.queryForList("select * from outing where id=? for update", id);
        if (rows.isEmpty()) fail(HttpStatus.NOT_FOUND, "活动不存在");
        return rows.getFirst();
    }
    private void owner(Map<String,Object> event, String name) {
        if (((Number) event.get("organizer_id")).longValue() != uid(name)) fail(HttpStatus.FORBIDDEN, "只能管理自己发布的活动");
    }
    private void bookable(Map<String,Object> event) {
        if (!"OPEN".equals(event.get("status"))) fail(HttpStatus.CONFLICT, "活动已取消");
        if (!time(event,"deadline").isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))))
            fail(HttpStatus.CONFLICT, "报名已经截止");
    }

    // All writers acquire the outing row first. READ_COMMITTED avoids stale booking snapshots.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String join(long id, String name) {
        var event = lock(id); bookable(event);
        long userId = uid(name);
        var old = db.queryForList("select status from booking where outing_id=? and user_id=?", id, userId);
        if (!old.isEmpty() && !"CANCELLED".equals(old.getFirst().get("status"))) return old.getFirst().get("status").toString();
        long used = db.queryForObject("select count(*) from booking where outing_id=? and status in ('CONFIRMED','CHECKED_IN')", Long.class, id);
        String status = used < ((Number) event.get("capacity")).longValue() ? "CONFIRMED" : "WAITLISTED";
        // A timestamp is not a reliable FIFO key: Windows clock ticks may be identical.
        long ticket=((Number)event.get("queue_sequence")).longValue()+1;
        db.update("update outing set queue_sequence=? where id=?",ticket,id);
        if (old.isEmpty()) db.update("insert into booking(outing_id,user_id,status,queued_at,queue_number) values(?,?,?,?,?)", id,userId,status,LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")),ticket);
        else db.update("update booking set status=?,queued_at=?,queue_number=? where outing_id=? and user_id=?", status,LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")),ticket,id,userId);
        return status;
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancel(long id, String name) {
        var event = lock(id); bookable(event);
        var rows = db.queryForList("select status from booking where outing_id=? and user_id=?", id,uid(name));
        if (rows.isEmpty() || "CANCELLED".equals(rows.getFirst().get("status"))) return;
        String old = rows.getFirst().get("status").toString();
        if ("CHECKED_IN".equals(old)) fail(HttpStatus.CONFLICT, "已签到，不可取消");
        db.update("update booking set status='CANCELLED' where outing_id=? and user_id=?", id,uid(name));
        if ("CONFIRMED".equals(old)) {
            var next = db.queryForList("select id from booking where outing_id=? and status='WAITLISTED' order by queue_number limit 1", id);
            if (!next.isEmpty()) db.update("update booking set status='CONFIRMED' where id=?", next.getFirst().get("id"));
        }
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelOuting(long id, String name) {
        var event = lock(id); owner(event,name);
        if (!time(event,"starts_at").isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")))) fail(HttpStatus.CONFLICT,"已开始的活动不可取消");
        db.update("update outing set status='CANCELLED' where id=?",id);
        db.update("update booking set status='CANCELLED' where outing_id=?",id);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<Map<String,Object>> roster(long id, String name) {
        owner(lock(id),name);
        return localDates(db.queryForList("select b.id,b.status,b.queued_at,b.queue_number,u.username from booking b join app_user u on u.id=b.user_id where b.outing_id=? order by b.queue_number",id));
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void checkIn(long id, long bookingId, String name) {
        var event=lock(id); owner(event,name);
        if (!"OPEN".equals(event.get("status"))) fail(HttpStatus.CONFLICT,"活动已取消");
        if (time(event,"starts_at").isAfter(LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")))) fail(HttpStatus.CONFLICT,"活动尚未开始");
        var rows=db.queryForList("select status from booking where id=? and outing_id=?",bookingId,id);
        if (rows.isEmpty()) fail(HttpStatus.NOT_FOUND,"报名不存在");
        String status=rows.getFirst().get("status").toString();
        if ("CHECKED_IN".equals(status)) return;
        if (!"CONFIRMED".equals(status)) fail(HttpStatus.CONFLICT,"只有正式成员可以签到");
        db.update("update booking set status='CHECKED_IN' where id=?",bookingId);
    }
    static void fail(HttpStatus status, String message) { throw new ResponseStatusException(status,message); }
}
