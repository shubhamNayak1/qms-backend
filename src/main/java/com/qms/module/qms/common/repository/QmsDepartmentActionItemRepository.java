package com.qms.module.qms.common.repository;

import com.qms.module.qms.common.entity.QmsDepartmentActionItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface QmsDepartmentActionItemRepository
        extends JpaRepository<QmsDepartmentActionItem, Long> {

    List<QmsDepartmentActionItem>
        findAllByDeptCommentIdAndIsDeletedFalseOrderByCreatedAtAsc(Long deptCommentId);

    /** Record screen: voided rows included. */
    List<QmsDepartmentActionItem> findAllByDeptCommentIdOrderByCreatedAtAsc(Long deptCommentId);

    Optional<QmsDepartmentActionItem> findByIdAndIsDeletedFalse(Long id);

    /** Mandatory actions of a record that are not done yet. */
    @Query("""
            SELECT a FROM QmsDepartmentActionItem a, QmsDepartmentComment c
            WHERE a.deptCommentId = c.id AND c.recordType = :type AND c.recordId = :recordId
              AND a.isDeleted = FALSE AND c.isDeleted = FALSE AND a.mandatory = TRUE AND a.status <> 'COMPLETED'
            ORDER BY a.id
            """)
    List<QmsDepartmentActionItem> findOpenMandatory(@Param("type") com.qms.common.enums.QmsRecordType type, @Param("recordId") Long recordId);

    /** Open actions of all departments that are due by a date. */
    @Query("""
            SELECT a, c FROM QmsDepartmentActionItem a, QmsDepartmentComment c
            WHERE a.deptCommentId = c.id AND a.isDeleted = FALSE AND c.isDeleted = FALSE
              AND a.status <> 'COMPLETED' AND COALESCE(a.extensionDate, a.targetDate) <= :until
            ORDER BY a.id
            """)
    List<Object[]> findOpenUntil(@Param("until") LocalDate until);

    /** Open actions of these departments that are due by a date, to remind them. */
    @Query("""
            SELECT a, c FROM QmsDepartmentActionItem a, QmsDepartmentComment c
            WHERE a.deptCommentId = c.id AND c.departmentId IN :departments AND a.isDeleted = FALSE AND c.isDeleted = FALSE
              AND a.status <> 'COMPLETED' AND COALESCE(a.extensionDate, a.targetDate) <= :until
            ORDER BY a.targetDate
            """)
    List<Object[]> findDueFor(@Param("departments") java.util.Collection<Long> departments, @Param("until") LocalDate until);
}
