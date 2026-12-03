export default function FeaturePending({ title, children }: { title: string; children: React.ReactNode }) {
  return <><p className="eyebrow">準備中の機能</p><h1>{title}</h1><section className="panel"><p>{children}</p><p className="muted">この機能は今後追加します。現在は出席受付と登録の流れを利用できます。</p></section></>;
}
