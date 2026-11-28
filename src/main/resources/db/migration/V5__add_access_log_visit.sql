-- The visit (browser session) each request belongs to, from the "visit" cookie, so the admin Journeys tab can follow
-- one visitor through the site. Null for rows recorded before this column existed.
ALTER TABLE access_log ADD COLUMN visit_id VARCHAR(36);

CREATE INDEX access_log_visit ON access_log (visit_id, id);
