-- The built-in super administrator is BaserasTech's account for setting a customer up.
-- The username stays; this name shows in the audit trail from now on.
UPDATE users
   SET first_name = 'BaserasTech', last_name = 'Support', initials = 'BT',
       department = 'BaserasTech', designation = 'Vendor support', updated_at = NOW(), updated_by = 'SYSTEM'
 WHERE is_system = TRUE AND username = 'superadmin';
