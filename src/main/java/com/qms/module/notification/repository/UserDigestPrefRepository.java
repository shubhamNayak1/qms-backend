package com.qms.module.notification.repository;

import com.qms.module.notification.entity.UserDigestPref;
import com.qms.module.notification.entity.UserDigestPref.Frequency;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserDigestPrefRepository extends JpaRepository<UserDigestPref, Long> {

    List<UserDigestPref> findAllByFrequency(Frequency frequency);
}
