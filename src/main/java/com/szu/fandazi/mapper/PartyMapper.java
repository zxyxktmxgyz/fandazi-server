package com.szu.fandazi.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.szu.fandazi.entity.Party;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PartyMapper extends BaseMapper<Party> {

	/**
	 * 悲观锁读饭局：取消前锁住该行，避免并发取消/加入把状态和人数改乱。
	 */
	@Select("SELECT * FROM party WHERE id = #{partyId} FOR UPDATE")
	Party selectByIdForUpdate(Long partyId);
}
