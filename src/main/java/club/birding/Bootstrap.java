package club.birding;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Bootstrap implements ApplicationRunner {
    private final Environment env; private final JdbcTemplate db; private final PasswordEncoder encoder;
    public Bootstrap(Environment env,JdbcTemplate db,PasswordEncoder encoder) { this.env=env;this.db=db;this.encoder=encoder; }
    public void run(ApplicationArguments args) {
        String name=env.getProperty("ORGANIZER_USERNAME"), password=env.getProperty("ORGANIZER_PASSWORD");
        if(name==null && password==null) return;
        if(name==null || !name.matches("[a-zA-Z0-9_]{3,40}") || password==null || password.length()<10 || password.length()>64 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new IllegalArgumentException("请同时设置合法的 ORGANIZER_USERNAME 和 10—64 位 ORGANIZER_PASSWORD");
        if(db.queryForObject("select count(*) from app_user where username=?",Long.class,name)==0)
            db.update("insert into app_user(username,password_hash,role) values(?,?,'ORGANIZER')",name,encoder.encode(password));
        else if(!"ORGANIZER".equals(db.queryForObject("select role from app_user where username=?",String.class,name)))
            throw new IllegalStateException("组织者用户名已被普通成员占用，请换一个用户名");
    }
}
