-- How often a printed copy was printed: 1 is the first print, more are reprints of the same numbered copy.
ALTER TABLE dms_copies ADD COLUMN print_count INT NOT NULL DEFAULT 1;
