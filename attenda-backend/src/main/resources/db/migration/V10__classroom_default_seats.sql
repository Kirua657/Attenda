-- 学校外の授業など、座席割当をしない教室を登録できるようにする。既存の教室はすべて座席を使う。
ALTER TABLE classrooms ADD COLUMN uses_seats boolean NOT NULL DEFAULT true;

-- 本館・別館の教室（V9）に、初期値の座席配置（配置版1・6行8列）を入れる。
-- 既に座席配置を作ってある教室には追加しない。例外の配置は座席管理・教室管理で別の配置版として作る。
INSERT INTO seats (classroom_id, layout_version, seat_code, row_position, column_position, is_active)
SELECT c.classroom_id, 1, 'R' || r || '-C' || col, r::smallint, col::smallint, true
FROM classrooms c
CROSS JOIN generate_series(1, 6) AS r
CROSS JOIN generate_series(1, 8) AS col
WHERE (c.classroom_name ~ '^(本館|別館)[0-9]{3}$' OR c.classroom_name = '本館702・703大広間')
  AND NOT EXISTS (SELECT 1 FROM seats s WHERE s.classroom_id = c.classroom_id);

UPDATE classrooms c SET current_layout_version = 1
WHERE (c.classroom_name ~ '^(本館|別館)[0-9]{3}$' OR c.classroom_name = '本館702・703大広間')
  AND NOT EXISTS (SELECT 1 FROM seats s WHERE s.classroom_id = c.classroom_id AND s.layout_version = c.current_layout_version);
