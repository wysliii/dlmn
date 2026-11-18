package com.ruoyi.common.config;

import com.baomidou.mybatisplus.core.injector.AbstractMethod;
import com.baomidou.mybatisplus.core.injector.DefaultSqlInjector;
import com.baomidou.mybatisplus.core.injector.methods.Delete;
import com.baomidou.mybatisplus.core.injector.methods.DeleteBatchByIds;
import com.baomidou.mybatisplus.core.injector.methods.DeleteById;
import com.baomidou.mybatisplus.core.injector.methods.DeleteByMap;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 自定义 MyBatis-Plus SQL 注入器：
 * 在执行逻辑删除时，若表包含 del_token 列，则同步将 del_token 更新为当前记录主键值，
 * 既保留历史删除数据，又避免业务唯一索引（如 project_code / username / uk_proj_date_hour）冲突。
 */
@Component
public class LogicDeleteSqlInjector extends DefaultSqlInjector {

    @Override
    public List<AbstractMethod> getMethodList(Class<?> mapperClass, TableInfo tableInfo) {
        List<AbstractMethod> methods = super.getMethodList(mapperClass, tableInfo);
        List<AbstractMethod> customized = new ArrayList<>(methods.size());
        for (AbstractMethod method : methods) {
            if (method instanceof Delete) {
                customized.add(new TokenAwareDelete());
            } else if (method instanceof DeleteByMap) {
                customized.add(new TokenAwareDeleteByMap());
            } else if (method instanceof DeleteById) {
                customized.add(new TokenAwareDeleteById());
            } else if (method instanceof DeleteBatchByIds) {
                customized.add(new TokenAwareDeleteBatchByIds());
            } else {
                customized.add(method);
            }
        }
        return customized;
    }

    private static String appendDelTokenSet(String baseSet, TableInfo tableInfo) {
        if (tableInfo != null && tableInfo.havePK() && hasDelTokenColumn(tableInfo)) {
            return baseSet + ", del_token=" + tableInfo.getKeyColumn();
        }
        return baseSet;
    }

    private static boolean hasDelTokenColumn(TableInfo tableInfo) {
        return tableInfo.getFieldList() != null && tableInfo.getFieldList().stream()
                .anyMatch(f -> "del_token".equalsIgnoreCase(f.getColumn()));
    }

    private static class TokenAwareDelete extends Delete {
        @Override
        protected String sqlLogicSet(TableInfo tableInfo) {
            return appendDelTokenSet(super.sqlLogicSet(tableInfo), tableInfo);
        }
    }

    private static class TokenAwareDeleteByMap extends DeleteByMap {
        @Override
        protected String sqlLogicSet(TableInfo tableInfo) {
            return appendDelTokenSet(super.sqlLogicSet(tableInfo), tableInfo);
        }
    }

    private static class TokenAwareDeleteById extends DeleteById {
        @Override
        protected String sqlLogicSet(TableInfo tableInfo) {
            return appendDelTokenSet(super.sqlLogicSet(tableInfo), tableInfo);
        }
    }

    private static class TokenAwareDeleteBatchByIds extends DeleteBatchByIds {
        @Override
        protected String sqlLogicSet(TableInfo tableInfo) {
            return appendDelTokenSet(super.sqlLogicSet(tableInfo), tableInfo);
        }
    }
}
