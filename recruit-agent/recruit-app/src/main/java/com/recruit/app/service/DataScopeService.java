package com.recruit.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.recruit.common.exception.BizException;
import com.recruit.common.exception.ErrorCode;
import com.recruit.common.security.SecurityUtils;
import com.recruit.domain.entity.Candidate;
import com.recruit.domain.entity.Job;
import com.recruit.domain.entity.MailAccount;
import com.recruit.infra.mapper.CandidateMapper;
import com.recruit.infra.mapper.JobMapper;
import com.recruit.infra.mapper.MailAccountMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 数据范围（ABAC）统一拼接：SELF / DEPT / DEPT_AND_CHILD / ALL。
 * 业务查询显式调用，避免全局 SQL 改写带来的联表歧义。
 */
@Service
@RequiredArgsConstructor
public class DataScopeService {

    private final CandidateMapper candidateMapper;
    private final MailAccountMapper mailAccountMapper;
    private final JobMapper jobMapper;

    /**
     * 候选人主数据直接带 dept_id / owner_user_id，可直接过滤。
     */
    public <T> void applyDirect(LambdaQueryWrapper<T> wrapper,
                                SFunction<T, ?> deptColumn, SFunction<T, ?> ownerColumn) {
        String scope = SecurityUtils.dataScope();
        if ("ALL".equals(scope)) {
            return;
        }
        Long deptId = SecurityUtils.deptId();
        Long userId = SecurityUtils.userId();
        switch (scope) {
            case "DEPT" -> {
                if (deptId == null) {
                    wrapper.apply("1 = 0");
                } else {
                    wrapper.eq(deptColumn, deptId);
                }
            }
            case "DEPT_AND_CHILD" -> {
                if (deptId == null) {
                    wrapper.apply("1 = 0");
                } else {
                    wrapper.and(w -> w.eq(deptColumn, deptId).or().inSql(deptColumn,
                            "SELECT id FROM t_recruit_dept WHERE FIND_IN_SET(" + deptId
                                    + ", ancestors)"));
                }
            }
            default -> wrapper.eq(ownerColumn, userId);
        }
    }

    /**
     * 简历/邀约/匹配通过候选人外键过滤。
     */
    public <T> void applyByCandidate(LambdaQueryWrapper<T> wrapper, SFunction<T, ?> candidateId) {
        applyBySubquery(wrapper, candidateId, "t_recruit_candidate");
    }

    /**
     * 邮件通过邮箱账户外键过滤（账户带 dept_id / owner_user_id）。
     */
    public <T> void applyByMailAccount(LambdaQueryWrapper<T> wrapper, SFunction<T, ?> accountId) {
        applyBySubquery(wrapper, accountId, "t_recruit_mail_account");
    }

    public void assertCandidate(Long candidateId) {
        if (candidateId == null || "ALL".equals(SecurityUtils.dataScope())) {
            return;
        }
        LambdaQueryWrapper<Candidate> wrapper = new LambdaQueryWrapper<Candidate>()
                .eq(Candidate::getId, candidateId)
                .eq(Candidate::getDelFlag, "0");
        applyDirect(wrapper, Candidate::getDeptId, Candidate::getOwnerUserId);
        if (candidateMapper.selectCount(wrapper) <= 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权访问该候选人");
        }
    }

    public void assertMailAccount(Long accountId) {
        if (accountId == null || "ALL".equals(SecurityUtils.dataScope())) {
            return;
        }
        LambdaQueryWrapper<MailAccount> wrapper = new LambdaQueryWrapper<MailAccount>()
                .eq(MailAccount::getId, accountId)
                .eq(MailAccount::getDelFlag, "0");
        applyDirect(wrapper, MailAccount::getDeptId, MailAccount::getOwnerUserId);
        if (mailAccountMapper.selectCount(wrapper) <= 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权访问该邮箱账户");
        }
    }

    public void assertJob(Long jobId) {
        if (jobId == null || "ALL".equals(SecurityUtils.dataScope())) {
            return;
        }
        LambdaQueryWrapper<Job> wrapper = new LambdaQueryWrapper<Job>().eq(Job::getId, jobId)
                .eq(Job::getDelFlag, "0");
        applyDirect(wrapper, Job::getDeptId, Job::getOwnerUserId);
        if (jobMapper.selectCount(wrapper) <= 0) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权访问该岗位");
        }
    }

    private <T> void applyBySubquery(LambdaQueryWrapper<T> wrapper, SFunction<T, ?> foreignKey,
                                     String table) {
        String scope = SecurityUtils.dataScope();
        if ("ALL".equals(scope)) {
            return;
        }
        Long deptId = SecurityUtils.deptId();
        Long userId = SecurityUtils.userId();
        String where;
        switch (scope) {
            case "DEPT" -> where = deptId == null ? "1 = 0" : "dept_id = " + deptId;
            case "DEPT_AND_CHILD" -> where = deptId == null ? "1 = 0"
                    : "(dept_id = " + deptId + " OR dept_id IN (SELECT id FROM t_recruit_dept"
                    + " WHERE FIND_IN_SET(" + deptId + ", ancestors)))";
            default -> where = "owner_user_id = " + userId;
        }
        wrapper.inSql(foreignKey, "SELECT id FROM " + table + " WHERE " + where + " AND del_flag = '0'");
    }
}
