package com.recruit.app.service;

import com.recruit.domain.entity.SysConfig;
import com.recruit.infra.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 业务配置读取（库表 + 本地缓存）。
 */
@Service
@RequiredArgsConstructor
public class ConfigService {

    private final SysConfigMapper sysConfigMapper;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String get(String key, String defaultValue) {
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        SysConfig config = sysConfigMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SysConfig>()
                        .eq(SysConfig::getConfigKey, key));
        if (config == null) {
            return defaultValue;
        }
        cache.put(key, config.getConfigValue());
        return config.getConfigValue();
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public double getDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(get(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public boolean getBool(String key, boolean defaultValue) {
        return Boolean.parseBoolean(get(key, String.valueOf(defaultValue)));
    }

    public List<SysConfig> list() {
        return sysConfigMapper.selectList(null);
    }

    public void update(String key, String value) {
        SysConfig config = sysConfigMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SysConfig>()
                        .eq(SysConfig::getConfigKey, key));
        if (config == null) {
            throw new com.recruit.common.exception.BizException(
                    com.recruit.common.exception.ErrorCode.NOT_FOUND, "配置项不存在: " + key);
        }
        config.setConfigValue(value);
        sysConfigMapper.updateById(config);
        cache.put(key, value);
    }
}
