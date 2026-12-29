package com.cwnupaa.backend.mapper;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.cwnupaa.backend.entity.RatingComposition;
import com.cwnupaa.backend.entity.RatingTermRecord;
import com.cwnupaa.backend.vo.CompetitionPoint;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class RatingPointStorageTests {
    @Test @EnabledIfEnvironmentVariable(named="PLANNER_TEST_PORT",matches="[0-9]+")
    void termAndCurrentPointLinesRoundTripAndCanBeCleared() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:"+System.getenv("PLANNER_TEST_PORT")+"/postgres","postgres","");
        var config=new MybatisConfiguration();
        config.addMapper(RatingCompositionMapper.class);
        config.addMapper(RatingTermRecordMapper.class);
        var factory=new MybatisSqlSessionFactoryBean();
        factory.setDataSource(ds);
        // This standalone session has no Spring transaction manager. The JDBC
        // factory honors openSession(false) so SET LOCAL and rollback are effective.
        factory.setTransactionFactory(new JdbcTransactionFactory());
        factory.setConfiguration(config);
        var migration=Files.readString(Path.of("../SQL/migration_besti_competition_points.sql")).replace("BEGIN;","").replace("COMMIT;","");
        try (var session=factory.getObject().openSession(false);
             var st=session.getConnection().createStatement()) {
            assertThat(session.getConnection().getAutoCommit()).isFalse();
            var schema="points_"+UUID.randomUUID().toString().replace("-","");
            try {
                st.execute("CREATE SCHEMA "+schema);
                st.execute("SET LOCAL search_path TO "+schema);
                try (var current=st.executeQuery("SELECT current_schema()")) {
                    assertThat(current.next()).isTrue();
                    assertThat(current.getString(1)).isEqualTo(schema);
                }
                st.execute("CREATE TABLE besti_member_record(id bigint)");
                st.execute("CREATE TABLE rating_composition(user_id bigint PRIMARY KEY, rating_certificate int, rating_contest int, rating_practice int, rating_all int)");
                st.execute("INSERT INTO rating_composition(user_id,rating_all) VALUES(2,0)");
                st.execute("CREATE TABLE rating_term_record(rating_record_id bigserial PRIMARY KEY, term_id bigint, LIKE rating_composition)");
                st.execute(migration);
                st.execute(migration);
                var mapper=session.getMapper(RatingCompositionMapper.class);
                var history=session.getMapper(RatingTermRecordMapper.class);
                var entry=mapper.selectById(2L);
                assertThat(entry.getCompetitionDetails()).isEmpty();
                var line=new CompetitionPoint("XCPC","ICPC 上海","2026-12-06","区域赛","银牌",700);
                entry.setCompetitionDetails(List.of(line));
                entry.setRatingAll(700);
                mapper.updateById(entry);
                var record=new RatingTermRecord();
                record.setUserId(2L);
                record.setTermId(3L);
                record.setCompetitionDetails(List.of(line));
                history.insert(record);
                session.clearCache();
                assertThat(mapper.selectById(2L).getCompetitionDetails().getFirst().points()).isEqualTo(700);
                entry.setCompetitionDetails(List.of());
                mapper.updateById(entry);
                session.clearCache();
                assertThat(mapper.selectById(2L).getCompetitionDetails()).isEmpty();
                assertThat(history.selectById(record.getRatingRecordId()).getCompetitionDetails()).containsExactly(line);
            } finally {
                session.rollback(true);
            }
        }
    }
}
