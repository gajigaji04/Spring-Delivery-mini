package com.sparta.deliverybackoffice.config;

import org.apache.ibatis.session.SqlSessionFactory;
import org.egovframe.rte.psl.dataaccess.mapper.MapperConfigurer;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import javax.sql.DataSource;

// MyBatis 연결 — eGovFrame의 MapperConfigurer가 @EgovMapper 인터페이스를 찾아 등록
@Configuration
public class MyBatisConfig {

    // MapperConfigurer가 이 빈 이름("sqlSession")을 기본값으로 찾으므로 이름을 바꾸지 않음
    @Bean(name = "sqlSession")
    public SqlSessionFactory sqlSession(DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(
                new PathMatchingResourcePatternResolver().getResources("classpath:/mapper/**/*.xml"));
        return factory.getObject();
    }

    // static: 다른 빈보다 먼저 만들어지는 등록기라, 설정 클래스가 너무 일찍 초기화되지 않게 함
    @Bean
    public static MapperConfigurer mapperConfigurer() {
        MapperConfigurer configurer = new MapperConfigurer();
        configurer.setBasePackage("com.sparta.deliverybackoffice");
        return configurer;
    }
}
