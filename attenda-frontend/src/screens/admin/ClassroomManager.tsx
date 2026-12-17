"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { api, errorMessage } from "@/lib/api";
import { allRows } from "@/lib/admin-api";
import type { AdminRow } from "@/types/reporting";
import RoomPicker, { isMapped, roomLabel, roomName } from "./RoomPicker";
import css from "./ClassroomManager.module.css";

type Layout = { layoutVersion: number; rowCount?: number; columnCount?: number; seatCount: number; isCurrent?: boolean };
/** 本館・別館の初期値の座席配置と同じ大きさ */
const DEFAULT_SIZE = { rows: 6, columns: 8 };
const validSize = (size: { rows: number; columns: number }) =>
  size.rows >= 1 && size.rows <= 30 && size.columns >= 1 && size.columns <= 30 && size.rows * size.columns <= 500;

function SizeInputs({ size, setSize, disabled }: {
  size: { rows: number; columns: number };
  setSize: (size: { rows: number; columns: number }) => void;
  disabled: boolean;
}) {
  return <>
    <label>行数<input type="number" min={1} max={30} value={size.rows} disabled={disabled}
      onChange={e => setSize({ ...size, rows: Number(e.target.value) })} /></label>
    <label>列数<input type="number" min={1} max={30} value={size.columns} disabled={disabled}
      onChange={e => setSize({ ...size, columns: Number(e.target.value) })} /></label>
  </>;
}

/** 選んだ教室の有効・無効、座席の使用、座席配置（標準と例外）を変更する */
function RoomDetail({ room, busy, run }: {
  room: AdminRow;
  busy: boolean;
  run: (task: () => Promise<string>, after?: "reload" | "deleted") => Promise<void>;
}) {
  const [layouts, setLayouts] = useState<{ id: string; key: number; items: Layout[]; error?: string } | null>(null);
  const [key, setKey] = useState(0);
  const [size, setSize] = useState(DEFAULT_SIZE);
  const [aisles,setAisles]=useState<string[]>([]);
  const fixed = isMapped(room);
  const usesSeats = room.usesSeats !== false;

  useEffect(() => {
    if (!usesSeats) return;
    const controller = new AbortController();
    api<{ items: Layout[] }>(`/api/admin/classrooms/${room.id}/layouts`, { signal: controller.signal })
      .then(response => setLayouts({ id: room.id, key, items: response.items }))
      .catch(err => { if (!controller.signal.aborted) setLayouts({ id: room.id, key, items: [], error: errorMessage(err) }); });
    return () => controller.abort();
  }, [room.id, usesSeats, key]);
  const current = layouts?.id === room.id && layouts.key === key ? layouts : null;

  async function patch(body: Record<string, boolean>) {
    await api<AdminRow>(`/api/admin/classrooms/${room.id}`, { method: "PATCH", body: { etag: room.etag, ...body } });
  }

  return <section className={css.detail} aria-label="選択中の教室">
    <header className={css.detailHead}>
      <h2>{roomLabel(roomName(room))}</h2>
      <span className={css.badge} data-off={room.isActive ? undefined : "yes"}>{room.isActive ? "有効" : "無効"}</span>
      {!fixed && <span className={css.badge} data-kind="irregular">イレギュラー</span>}
    </header>
    <div className={css.actions}>
      <button className="secondary compact" disabled={busy} onClick={() => void run(async () => {
        await patch({ isActive: !room.isActive });
        return room.isActive ? "教室を無効にしました。授業の教室としては選べなくなります。" : "教室を有効にしました。";
      })}>{room.isActive ? "無効にする" : "有効にする"}</button>
      {!fixed && <button className="secondary compact" disabled={busy} onClick={() => void run(async () => {
        await patch({ usesSeats: !usesSeats });
        return usesSeats ? "座席を使わない教室にしました。この教室の授業は座席割当なしで始められます。" : "座席を使う教室にしました。座席配置を作成してください。";
      })}>{usesSeats ? "座席を使わない教室にする" : "座席を使う教室にする"}</button>}
      {!fixed && <button className={`compact ${css.danger}`} disabled={busy} onClick={() => {
        if (!confirm(`「${roomName(room)}」を削除しますか？この操作は元に戻せません。`)) return;
        void run(async () => {
          await api<void>(`/api/admin/classrooms/${room.id}`, { method: "DELETE" });
          return `「${roomName(room)}」を削除しました。`;
        }, "deleted");
      }}>この教室を削除</button>}
    </div>
    {fixed && <p className="muted">本館・別館の教室は削除できません。使わない場合は無効にしてください。</p>}

    {!usesSeats ? <p className="notice">この教室は座席を使いません。授業で選ぶと、座席の割当をせずに授業を始められます。</p> : <>
      <h3>座席配置</h3>
      <p className="muted">「標準」の配置が授業で自動的に使われます。例外の並び方は別の配置版として作成し、授業ごとに座席管理で選べます。</p>
      {current?.error && <p className="error" role="alert">{current.error}</p>}
      {!current ? <p aria-busy="true">座席配置を読み込んでいます…</p> : current.items.length === 0 ?
        <p className="muted">まだ座席配置がありません。下で作成してください。</p> :
        <div className="table-scroll"><table className={css.table}>
          <thead><tr><th>配置版</th><th>大きさ</th><th>席数</th><th>状態</th><th>操作</th></tr></thead>
          <tbody>{current.items.map(layout => <tr key={layout.layoutVersion}>
            <td>配置{layout.layoutVersion}</td>
            <td>{layout.rowCount && layout.columnCount ? `${layout.rowCount}行×${layout.columnCount}列` : "—"}</td>
            <td>{layout.seatCount}席</td>
            <td>{layout.isCurrent ? <b>標準</b> : "例外用"}</td>
            <td>{!layout.isCurrent && <button className="secondary compact" disabled={busy} onClick={() => void run(async () => {
              await api(`/api/admin/classrooms/${room.id}/current-layout`, { method: "PUT", body: { layoutVersion: layout.layoutVersion } });
              setKey(value => value + 1);
              return `配置${layout.layoutVersion}を標準にしました。すでに設定済みの授業の配置は変わりません。`;
            })}>標準にする</button>}</td>
          </tr>)}</tbody>
        </table></div>}
      <div className={css.row}>
        <SizeInputs size={size} setSize={value=>{setSize(value);setAisles([])}} disabled={busy} />
        {validSize(size)&&<details><summary>通路・机のない場所を指定（{size.rows*size.columns-aisles.length}席）</summary>
          <div className={css.aisles} style={{gridTemplateColumns:"repeat("+size.columns+", 44px)"}}>
            {Array.from({length:size.rows*size.columns},(_,index)=>{
              const cell=(Math.floor(index/size.columns)+1)+"-"+(index%size.columns+1);
              const gap=aisles.includes(cell);
              return <button key={cell} type="button" disabled={busy} aria-label={cell+"を通路にする"} aria-pressed={gap}
                onClick={()=>setAisles(gap?aisles.filter(item=>item!==cell):[...aisles,cell])}>{gap?"通路":cell}</button>;
            })}
          </div>
        </details>}
        <button className="secondary" disabled={busy || !validSize(size)||aisles.length===size.rows*size.columns} onClick={() => void run(async () => {
          const layout = await api<Layout>(`/api/admin/classrooms/${room.id}/layouts`, { method: "POST", body: { rows: size.rows, columns: size.columns,aisles } });
          setKey(value => value + 1);
          return `配置${layout.layoutVersion}（${size.rows}行×${size.columns}列）を作成しました。${layout.isCurrent ? "標準の配置にしました。" : "標準にする場合は「標準にする」を押してください。"}`;
        })}>別の座席配置を作成</button>
      </div>
    </>}
  </section>;
}

/** 学校外の授業などのイレギュラーな教室を登録する */
function NewRoomForm({ busy, run }: {
  busy: boolean;
  run: (task: () => Promise<string>, after?: "reload" | "deleted") => Promise<void>;
}) {
  const [name, setName] = useState("");
  const [usesSeats, setUsesSeats] = useState(false);
  const [size, setSize] = useState(DEFAULT_SIZE);
  return <form className={css.newRoom} onSubmit={event => {
    event.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) return;
    void run(async () => {
      const room = await api<AdminRow>("/api/admin/classrooms", { method: "POST", body: { classroomName: trimmed, usesSeats, isActive: true } });
      if (usesSeats) await api(`/api/admin/classrooms/${room.id}/layouts`, { method: "POST", body: { rows: size.rows, columns: size.columns } });
      setName("");
      return `「${trimmed}」を登録しました。${usesSeats ? `座席配置（${size.rows}行×${size.columns}列）も作成しました。` : "座席は使いません。"}`;
    });
  }}>
    <h2>イレギュラーな教室の新規登録</h2>
    <p className="muted">学校外での授業など、本館・別館以外の場所を登録します。座席割当が必要ない場所は「座席を使う」を外したままにしてください。</p>
    <div className={css.row}>
      <label className={css.grow}>教室名<input required maxLength={50} value={name} disabled={busy} placeholder="例：市民体育館、オンライン実習先"
        onChange={e => setName(e.target.value)} /></label>
      <label className={css.check}><input type="checkbox" checked={usesSeats} disabled={busy} onChange={e => setUsesSeats(e.target.checked)} />座席を使う</label>
    </div>
    {usesSeats && <div className={css.row}><SizeInputs size={size} setSize={setSize} disabled={busy} /></div>}
    <button disabled={busy || !name.trim() || (usesSeats && !validSize(size))}>登録する</button>
  </form>;
}

export default function ClassroomManager() {
  const [rooms, setRooms] = useState<AdminRow[] | null>(null);
  const [selected, setSelected] = useState("");
  const [reload, setReload] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    allRows("classrooms", controller.signal).then(items => { setRooms(items); setError(""); })
      .catch(err => { if (!controller.signal.aborted) setError(errorMessage(err)); });
    return () => controller.abort();
  }, [reload]);

  async function run(task: () => Promise<string>, after: "reload" | "deleted" = "reload") {
    setBusy(true); setError(""); setNotice("");
    try {
      const message = await task();
      if (after === "deleted") setSelected("");
      setNotice(message);
      setReload(value => value + 1);
    } catch (err) {
      setError(errorMessage(err));
    } finally {
      setBusy(false);
    }
  }

  const room = rooms?.find(item => item.id === selected);
  const irregular = (rooms ?? []).filter(item => !isMapped(item)).sort((a, b) => a.label.localeCompare(b.label, "ja"));

  return <>
    <h1>教室管理</h1>
    <p className="muted">本館・別館の教室は登録済みです。図から教室を選ぶと、有効・無効や座席配置を変更できます。授業への割当は<Link href="/admin/seats">座席を割り当てる</Link>画面で行います。</p>
    {error && <p className="error" role="alert">{error}</p>}
    {notice && <p className="notice" role="status">{notice}</p>}
    {!rooms ? !error && <p aria-busy="true">教室を読み込んでいます…</p> : <>
      <section className={css.panel}>
        <RoomPicker manage rooms={rooms} value={selected} disabled={busy} onChange={setSelected} />
      </section>
      {room && <RoomDetail key={room.id} room={room} busy={busy} run={run} />}

      <section className={css.panel}>
        <h2>イレギュラーな教室</h2>
        <div className="table-scroll"><table className={css.table}>
          <thead><tr><th>教室名</th><th>座席</th><th>状態</th><th>操作</th></tr></thead>
          <tbody>
            {irregular.map(item => <tr key={item.id} data-selected={item.id === selected ? "yes" : undefined}>
              <td>{item.label}</td>
              <td>{item.usesSeats === false ? "使わない" : "使う"}</td>
              <td>{item.isActive ? "有効" : "無効"}</td>
              <td><button className="secondary compact" disabled={busy} aria-pressed={item.id === selected}
                onClick={() => setSelected(item.id)}>選択</button></td>
            </tr>)}
            {irregular.length === 0 && <tr><td colSpan={4}>登録されたイレギュラーな教室はありません。</td></tr>}
          </tbody>
        </table></div>
        <NewRoomForm busy={busy} run={run} />
      </section>
    </>}
  </>;
}
