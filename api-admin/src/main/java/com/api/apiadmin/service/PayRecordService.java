package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.PayRecord;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.PayRecordMapper;
import com.api.apiadmin.util.DateRangeUtil;
import com.baomidou.mybatisplus.core.toolkit.ObjectUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
public class PayRecordService extends ServiceImpl<PayRecordMapper, PayRecord> {
    @Autowired
    private PayRecordMapper payRecordMapper;
    @Transactional(rollbackFor = Exception.class)
    public SaResult save1(PayRecord payRecord) {
        if (ObjectUtils.isEmpty(payRecord)) {
            return SaResult.error("支付记录不能为空");
        }
        try {
            int result = payRecordMapper.insert(payRecord);
            if (result > 0) {
                return SaResult.ok("保存成功");
            } else {
                return SaResult.error("保存失败");
            }
        } catch (Exception e) {
            log.error("保存支付记录异常", e);
            // 必须继续抛出：@Transactional 靠异常传播触发回滚。
            // 这里如果吞掉异常，payNotify 后续「加额度 / 写充值记录」会在同一事务里照常提交，
            // 出现「没有支付流水但额度已到账」的对不上账记录。
            throw new IllegalStateException("保存支付记录失败：" + e.getMessage(), e);
        }
    }

    /**
     * 该订单是否已写过支付流水。
     *
     * <p>补单路径下订单已经是"已支付"，支付流水可能上一次就写过了；
     * 不判断直接插会出现同一订单两条收款记录，对账时对不上。
     */
    public boolean existsByOrderId(Long orderId) {
        if (orderId == null) {
            return false;
        }
        return count(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<PayRecord>()
                .eq(PayRecord::getOrderId, orderId)) > 0;
    }

    /**
     * 分页查询支付流水，支持按用户、订单、交易号和日期筛选。
     *
     * @param orderNo 商户订单号（精确）
     * @param tradeNo 支付宝交易号（精确），对账时按上游流水号反查
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, Long userId,
                                    String orderNo, String tradeNo,
                                    String startDate, String endDate) {
        LocalDateTime start = DateRangeUtil.dayStart(startDate);
        LocalDateTime end = DateRangeUtil.dayEnd(endDate);

        MPJLambdaWrapper<PayRecord> wrapper = JoinWrappers.lambda(PayRecord.class)
                .selectAll(PayRecord.class)
                .selectAs(User::getUsername, PayRecord::getUsername)
                .leftJoin(User.class, User::getId, PayRecord::getUserId)
                .eq(userId != null, PayRecord::getUserId, userId)
                .eq(StrUtil.isNotBlank(orderNo), PayRecord::getOrderNo, orderNo)
                .eq(StrUtil.isNotBlank(tradeNo), PayRecord::getTradeNo, tradeNo)
                .ge(start != null, PayRecord::getCreateTime, start)
                .le(end != null, PayRecord::getCreateTime, end)
                .orderByDesc(PayRecord::getCreateTime);

        Page<PayRecord> page = new Page<>(pageNum, pageSize);
        Page<PayRecord> result = payRecordMapper.selectJoinPage(page, PayRecord.class, wrapper);
        return SaResult.ok().setData(result);
    }
}
