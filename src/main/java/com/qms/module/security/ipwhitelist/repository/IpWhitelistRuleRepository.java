package com.qms.module.security.ipwhitelist.repository;

import com.qms.module.security.ipwhitelist.entity.IpWhitelistRule;
import com.qms.module.security.ipwhitelist.entity.IpWhitelistRule.Scope;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface IpWhitelistRuleRepository extends JpaRepository<IpWhitelistRule, Long> {
    List<IpWhitelistRule> findAllByScopeAndEnabledTrueAndIsDeletedFalse(Scope scope);
    List<IpWhitelistRule> findAllByScopeAndUserIdAndEnabledTrueAndIsDeletedFalse(Scope scope, Long userId);
    List<IpWhitelistRule> findAllByScopeAndRoleNameInAndEnabledTrueAndIsDeletedFalse(Scope scope, Collection<String> roleNames);
    List<IpWhitelistRule> findAllByIsDeletedFalseOrderByScopeAscCidrAsc();
}
