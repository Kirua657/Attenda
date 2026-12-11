"use client";

import type { AdminRow } from "@/types/reporting";
import css from "./RoomPicker.module.css";

/** 校舎の教室は固定（DBはV9で用意）。教室名は「建物名＋部屋番号」で、ここの図と対応させる。 */
type Floor = { floor: number; rooms: string[] };
const buildings: { name: string; floors: Floor[] }[] = [
  { name: "本館", floors: [
    { floor: 7, rooms: ["701", "702", "703"] },
    { floor: 6, rooms: ["601", "602", "603"] },
    { floor: 5, rooms: ["501", "502", "503"] },
    { floor: 4, rooms: ["401", "402", "403"] },
    { floor: 3, rooms: ["301", "302", "303"] },
    { floor: 2, rooms: ["201"] },
    { floor: 1, rooms: ["101"] },
  ] },
  { name: "別館", floors: [
    { floor: 2, rooms: ["201", "202", "203"] },
    { floor: 1, rooms: ["101", "102", "103"] },
  ] },
];
/** 702と703は壁を外すと1つの大広間になる。大広間は別の教室として座席配置を持つ。 */
const HALL = "本館702・703大広間";
const HALL_PARTS = ["本館702", "本館703"];
const mapped = new Set([...buildings.flatMap(b => b.floors.flatMap(f => f.rooms.map(r => b.name + r))), HALL]);

export function roomName(room: AdminRow) {
  return String(room.classroomName ?? room.label);
}
/** 本館・別館の図にある教室か（それ以外は学校外などのイレギュラーな教室） */
export function isMapped(room: AdminRow) {
  return mapped.has(roomName(room));
}
export function roomLabel(name: string) {
  return name === HALL ? "本館702・703（大広間）" : name;
}

export default function RoomPicker({ rooms, value, currentId, disabled, onChange, manage = false }: {
  rooms: AdminRow[];
  /** 選択中の教室ID */
  value: string;
  /** 授業に保存済みの教室。無効にした教室でも選べるようにする */
  currentId?: string;
  disabled: boolean;
  onChange: (classroomId: string) => void;
  /** 教室管理用。無効の教室も選べ、「その他の教室」は図の下に別で表示するので出さない */
  manage?: boolean;
}) {
  const byName = new Map(rooms.map(room => [roomName(room), room]));
  const usable = (room: AdminRow | undefined): room is AdminRow =>
    !!room && (manage || Boolean(room.isActive) || room.id === currentId);
  const selected = rooms.find(room => room.id === value);
  const selectedName = selected ? roomName(selected) : "";
  const hall = byName.get(HALL);
  const others = manage ? [] : rooms.filter(room => !isMapped(room) && usable(room))
    .sort((a, b) => a.label.localeCompare(b.label, "ja"));

  function pick(name: string) {
    const room = byName.get(name);
    if (!usable(room) || disabled) return;
    // 702を選んだ状態で703（またはその逆）を押すと大広間になる
    const partner = HALL_PARTS.find(part => part !== name);
    if (HALL_PARTS.includes(name) && partner === selectedName && usable(hall)) {
      onChange(hall.id);
      return;
    }
    onChange(room.id);
  }

  function isOn(name: string) {
    return name === selectedName || (selectedName === HALL && HALL_PARTS.includes(name));
  }

  return <div className={css.picker}>
    <div className={css.campus}>
      {buildings.map(building => <section key={building.name} className={css.building} aria-label={building.name}>
        <h4>{building.name}</h4>
        {building.floors.map(({ floor, rooms: numbers }) => <div key={floor} className={css.floor}>
          <span className={css.level}>{floor}階</span>
          <div className={css.rooms} data-single={numbers.length === 1 ? "yes" : undefined}>
            {numbers.map(number => {
              const name = building.name + number;
              const room = byName.get(name);
              const merged = selectedName === HALL && HALL_PARTS.includes(name);
              return <button key={number} type="button" aria-label={name} aria-pressed={isOn(name)}
                data-merged={merged ? "yes" : undefined} data-inactive={manage && room && !room.isActive ? "yes" : undefined}
                disabled={disabled || !usable(room)}
                title={!room ? "この教室は登録されていません" : !usable(room) ? "この教室は無効です" : manage && !room.isActive ? "無効" : undefined}
                onClick={() => pick(name)}>
                {number}
              </button>;
            })}
          </div>
        </div>)}
      </section>)}
    </div>
    {hall && <p className={css.hint}>本館の702、703は続けて選ぶことができます。</p>}
    {others.length > 0 && <div className={css.others}>
      <span>その他の教室：</span>
      {others.map(room => <button key={room.id} type="button" aria-pressed={room.id === value}
        disabled={disabled} onClick={() => onChange(room.id)}>{room.label}</button>)}
    </div>}
    <p className={css.current} aria-live="polite">選択中：<b>{selectedName ? roomLabel(selectedName) : "なし"}</b></p>
  </div>;
}
