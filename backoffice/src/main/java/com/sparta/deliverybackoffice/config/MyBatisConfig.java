package com.sparta.deliverybackoffice.config;

import org.apache.ibatis.session.SqlSessionFactory;
import org.egovframe.rte.psl.dataaccess.mapper.MapperConfigurer;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import javax.sql.DataSource;

@Configuration
public class MyBatisConfig {

    // MapperConfigurer가 이 이름으로 찾으므로 바꾸면 안 된다
    @Bean(name = "sqlSession")
    public SqlSessionFactory sqlSession(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(
                new PathMatchingResourcePatternResolver().getResources("classpath:/mapper/**/*.xml"));
        return factory.getObject();
    }

    // 다른 빈보다 먼저 만들어지므로 static으로 둬 설정 클래스가 일찍 초기화되지 않게 한다
    @Bean
    public static MapperConfigurer mapperConfigurer() {
        MapperConfigurer configurer = new MapperConfigurer();
        configurer.setBasePackage("com.sparta.deliverybackoffice");
        return configurer;
    }
}
