package club.birding;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000"})
@AutoConfigureMockMvc
class ClubTests {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        String url=System.getenv("TEST_DB_URL");
        if(url!=null) {
            if(!url.matches("jdbc:mysql://[^/]+/birding_test(?:[?].*)?"))
                throw new IllegalArgumentException("TEST_DB_URL 必须指向专用的 birding_test 测试库");
            properties.add("spring.datasource.url",()->url);
            properties.add("spring.datasource.username",()->System.getenv("TEST_DB_USER"));
            properties.add("spring.datasource.password",()->System.getenv("TEST_DB_PASSWORD"));
        }
    }
    @Autowired ClubService club;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @BeforeEach void setup() {
        db.update("delete from booking");db.update("delete from outing");db.update("delete from app_user");
        addUser("owner","ORGANIZER");addUser("other","ORGANIZER");
        for(int i=0;i<16;i++) addUser("member"+i,"MEMBER");
    }
    void addUser(String name,String role){db.update("insert into app_user(username,password_hash,role) values(?,?,?)",name,encoder.encode("test-password-only"),role);}
    long event(int capacity) {
        club.create("owner",new Api.CreateOuting("湿地观鸟","东门","带上望远镜",capacity,LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(2),LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(1)));
        return db.queryForObject("select max(id) from outing",Long.class);
    }
    String bookingStatus(long id,String name){return db.queryForObject("select b.status from booking b join app_user u on u.id=b.user_id where b.outing_id=? and u.username=?",String.class,id,name);}
    @Test void queuePromotesInOrderAndCancellationIsIdempotent() {
        long id=event(1);
        assertEquals("CONFIRMED",club.join(id,"member0"));
        assertEquals("WAITLISTED",club.join(id,"member1"));
        assertEquals("WAITLISTED",club.join(id,"member2"));
        club.cancel(id,"member0");club.cancel(id,"member0");
        assertEquals("CONFIRMED",bookingStatus(id,"member1"));assertEquals("WAITLISTED",bookingStatus(id,"member2"));
        assertEquals("WAITLISTED",club.join(id,"member0"));
        // Force identical timestamps: FIFO must depend on tickets, not clock precision or old IDs.
        db.update("update booking set queued_at=? where outing_id=?",LocalDateTime.of(2030,1,1,0,0),id);
        club.cancel(id,"member1");assertEquals("CONFIRMED",bookingStatus(id,"member2"));
    }
    @Test void repeatedJoinDoesNotCreateRowsOrConsumeMoreSeats() {
        long id=event(2);club.join(id,"member0");club.join(id,"member0");
        assertEquals(1,db.queryForObject("select count(*) from booking where outing_id=?",Integer.class,id));
    }
    @Test void concurrentJoinNeverExceedsCapacity() throws Exception {
        long id=event(3);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(12)) {
            List<Future<String>> futures=new ArrayList<>();
            for(int i=0;i<12;i++){final String name="member"+i;futures.add(pool.submit(()->{start.await();return club.join(id,name);}));}
            start.countDown();for(var f:futures) f.get(20,TimeUnit.SECONDS);
        }
        assertEquals(3,db.queryForObject("select count(*) from booking where outing_id=? and status='CONFIRMED'",Integer.class,id));
        assertEquals(9,db.queryForObject("select count(*) from booking where outing_id=? and status='WAITLISTED'",Integer.class,id));
    }
    @Test void concurrentCancellationAndJoinPreservesQueue() throws Exception {
        long id=event(1);club.join(id,"member0");club.join(id,"member1");
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var cancel=pool.submit(()->{start.await();club.cancel(id,"member0");return true;});
            var join=pool.submit(()->{start.await();return club.join(id,"member2");});start.countDown();
            cancel.get(20,TimeUnit.SECONDS);join.get(20,TimeUnit.SECONDS);
        }
        assertEquals("CONFIRMED",bookingStatus(id,"member1"));assertEquals("WAITLISTED",bookingStatus(id,"member2"));
    }
    @Test void deadlineAndOwnershipAreEnforced() {
        long id=event(1);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.cancelOuting(id,"other"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.roster(id,"member0"));
        db.update("update outing set deadline=? where id=?",LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).minusMinutes(1),id);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.join(id,"member0"));
    }
    @Test void eventCancellationInvalidatesAllBookings() {
        long id=event(1);club.join(id,"member0");club.join(id,"member1");club.cancelOuting(id,"owner");
        assertEquals("CANCELLED",bookingStatus(id,"member0"));assertEquals("CANCELLED",bookingStatus(id,"member1"));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.join(id,"member2"));
    }
    @Test void checkInIsOwnerOnlyAndIdempotent() {
        long id=event(1);club.join(id,"member0");
        long booking=db.queryForObject("select id from booking where outing_id=?",Long.class,id);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.checkIn(id,booking,"owner"));
        db.update("update outing set starts_at=? where id=?",LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).minusMinutes(1),id);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->club.checkIn(id,booking,"other"));
        club.checkIn(id,booking,"owner");club.checkIn(id,booking,"owner");assertEquals("CHECKED_IN",bookingStatus(id,"member0"));
    }
    @Test void httpAuthenticationCsrfAndRegistration() throws Exception {
        mvc.perform(get("/api/outings")).andExpect(status().isOk());
        mvc.perform(post("/api/outings/1/join").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/outings/1/join").with(user("member0"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"new_member\",\"password\":\"a-long-password\"}")).andExpect(status().isCreated());
        assertEquals("MEMBER",db.queryForObject("select role from app_user where username='new_member'",String.class));
        assertNotEquals("a-long-password",db.queryForObject("select password_hash from app_user where username='new_member'",String.class));
        mvc.perform(post("/api/login").with(csrf()).param("username","new_member").param("password","a-long-password")).andExpect(status().isNoContent());
        mvc.perform(post("/api/login").with(csrf()).param("username","new_member").param("password","wrong")).andExpect(status().isUnauthorized());
    }
    @Test void invalidActivityAndMemberPublishingAreRejected() throws Exception {
        String payload="{\"title\":\"观鸟\",\"location\":\"湿地\",\"description\":\"\",\"capacity\":1,\"startsAt\":\"2035-12-02T09:00:00\",\"deadline\":\"2035-12-01T09:00:00\"}";
        mvc.perform(post("/api/outings").with(user("member0")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isForbidden());
        mvc.perform(post("/api/outings").with(user("owner")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(payload.replace("\"capacity\":1","\"capacity\":0"))).andExpect(status().isBadRequest());
    }
}
