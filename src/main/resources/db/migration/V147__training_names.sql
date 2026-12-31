-- Trainings given in the app never stored who they were for, so lists and
-- department figures showed "—". Fill the names in; new ones store them.
UPDATE lms_enrollments e
   SET user_name       = TRIM(CONCAT(u.first_name, ' ', u.last_name)),
       user_email      = COALESCE(e.user_email, u.email),
       user_department = COALESCE(e.user_department, u.department)
  FROM users u
 WHERE u.id = e.user_id AND e.user_name IS NULL;

UPDATE lms_certificates c
   SET user_name = TRIM(CONCAT(u.first_name, ' ', u.last_name))
  FROM users u
 WHERE u.id = c.user_id AND c.user_name IS NULL;

UPDATE lms_training_needs n
   SET user_name = TRIM(CONCAT(u.first_name, ' ', u.last_name))
  FROM users u
 WHERE u.id = n.user_id AND n.user_name IS NULL;
