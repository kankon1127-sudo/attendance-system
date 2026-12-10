package com.wkrepo.system.config;

import com.wkrepo.system.interceptor.PermissionInterceptor;
import com.wkrepo.system.interceptor.ScheduleCsrfInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;
import org.springframework.web.servlet.i18n.SessionLocaleResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Locale;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    
    @Autowired
    private PermissionInterceptor permissionInterceptor;

    @Autowired
    private ScheduleCsrfInterceptor scheduleCsrfInterceptor;

    @Bean
    public LocaleResolver localeResolver() {
        SessionLocaleResolver resolver = new SessionLocaleResolver();
        resolver.setDefaultLocale(Locale.JAPANESE);
        return resolver;
    }

    @Bean
    public LocaleChangeInterceptor localeChangeInterceptor() {
        LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
        interceptor.setParamName("lang");
        return interceptor;
    }
    
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(localeChangeInterceptor());
        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/**")
                // /schedule/guest/**：日程調整のゲスト用リンク（ログイン不要。トークンで 1 件のイベントだけ）
                .excludePathPatterns("/login", "/css/**", "/js/**", "/h2-console/**", "/schedule/guest/**");
        // 日程調整だけの CSRF 対策（POST などでトークンを確認する）
        registry.addInterceptor(scheduleCsrfInterceptor)
                .addPathPatterns("/schedule", "/schedule/**");
    }
}
