-- Run archival is gone; a run archived earlier counts as finished.
UPDATE training_run SET state = 'FINISHED' WHERE state = 'ARCHIVED';
