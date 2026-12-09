CREATE TABLE lesson_seat_exclusions (
    lesson_id bigint NOT NULL REFERENCES lessons(lesson_id) ON DELETE CASCADE,
    seat_id bigint NOT NULL REFERENCES seats(seat_id),
    PRIMARY KEY (lesson_id,seat_id)
);

-- A different room or layout has its own set of physical seats.
CREATE FUNCTION clear_lesson_seat_exclusions() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM lesson_seat_exclusions WHERE lesson_id=NEW.lesson_id;
    RETURN NEW;
END;
$$;
CREATE TRIGGER reset_lesson_seat_exclusions AFTER UPDATE OF classroom_id,seat_layout_version ON lessons
FOR EACH ROW WHEN (OLD.classroom_id IS DISTINCT FROM NEW.classroom_id
    OR OLD.seat_layout_version IS DISTINCT FROM NEW.seat_layout_version)
EXECUTE FUNCTION clear_lesson_seat_exclusions();
