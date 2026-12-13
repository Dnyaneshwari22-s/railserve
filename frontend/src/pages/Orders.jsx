import { useEffect, useState } from 'react';
import { api, errMsg, getUser } from '../api';
import { Badge, History, Pager, useAct, useList, useStations } from '../ui';

const NEXT = { PLACED: 'ACCEPTED', PREPARING: 'DISPATCHED', DISPATCHED: 'RECEIVED_AT_STATION', RECEIVED_AT_STATION: 'OUT_FOR_DELIVERY' };
const nextOf = (o) => (o.status === 'ACCEPTED' ? (o.type === 'FOOD' ? 'PREPARING' : 'DISPATCHED') : NEXT[o.status]);
// Which role operates which step (the server enforces this too).
const KITCHEN_STEPS = ['PLACED', 'ACCEPTED', 'PREPARING'], STATION_STEPS = ['DISPATCHED', 'RECEIVED_AT_STATION'];

function NewOrder({ onDone }) {
  const [type, setType] = useState('FOOD'), [products, setProducts] = useState([]), [cart, setCart] = useState({});
  const [stations] = useStations(), [station, setStation] = useState(1), [err, setErr] = useState('');
  const [key, setKey] = useState(() => crypto.randomUUID()); // same key on retry, new key after success
  useEffect(() => { api.get('/api/products', { params: { type } }).then((r) => setProducts(r.data)); setCart({}); }, [type]);
  const items = Object.entries(cart).filter(([, q]) => q > 0).map(([productId, qty]) => ({ productId: Number(productId), qty }));
  const total = items.reduce((s, i) => s + i.qty * products.find((p) => p.id === i.productId).price, 0);
  const place = async () => {
    try { await api.post(`/api/${type.toLowerCase()}/orders`, { stationId: Number(station), items }, { headers: { 'Idempotency-Key': key } }); setKey(crypto.randomUUID()); setCart({}); setErr(''); onDone(); } catch (e) { setErr(errMsg(e)); }
  };
  return (
    <div className="card"><b>New order</b>
      <div className="bar">
        <select value={type} onChange={(e) => setType(e.target.value)}><option>FOOD</option><option>GROCERY</option></select>
        <select value={station} onChange={(e) => setStation(e.target.value)}>{stations.map((s) => <option key={s.id} value={s.id}>Deliver to {s.code}</option>)}</select>
      </div>
      {products.map((p) => (
        <div key={p.id} className="line">{p.name} · ₹{p.price} {type === 'GROCERY' && <small>(stock {p.stock})</small>}
          <input type="number" min="0" max="50" value={cart[p.id] || 0} onChange={(e) => setCart({ ...cart, [p.id]: Number(e.target.value) })} /></div>))}
      <p><b>Total ₹{total}</b></p>{err && <p className="err">{err}</p>}
      <button disabled={!items.length} onClick={place}>Place order</button>
    </div>);
}

export default function Orders() {
  const user = getUser();
  const isAdmin = ['SUPER_ADMIN', 'STATION_ADMIN'].includes(user.role);
  const [type, setType] = useState('');
  const { rows, totalPages, page, setPage, load, err } = useList('/api/orders', { type: type || undefined });
  const [msg, act] = useAct(load);
  const [couriers, setCouriers] = useState({}), [pick, setPick] = useState({}), [otp, setOtp] = useState({}), [shown, setShown] = useState({}), [hist, setHist] = useState(null);

  useEffect(() => {
    if (!isAdmin) return;
    [...new Set(rows.map((r) => r.stationId))].forEach((id) =>
      api.get('/api/partners/delivery', { params: { stationId: id } }).then((r) => setCouriers((c) => ({ ...c, [id]: r.data }))));
  }, [rows]); // eslint-disable-line react-hooks/exhaustive-deps

  const call = (o, path, body) => act(() => api.post(`/api/orders/${o.id}/${path}`, body));
  const setStatus = (o, s) => act(() => api.patch(`/api/orders/${o.id}/status`, { status: s }));

  const actions = (o) => {
    const out = [], next = nextOf(o), role = user.role;
    const mine = role === 'SUPER_ADMIN' || (role === 'KITCHEN_OR_STORE_ADMIN' && KITCHEN_STEPS.includes(o.status))
      || (role === 'STATION_ADMIN' && STATION_STEPS.includes(o.status)) || (role === 'STATION_ADMIN' && o.status === 'RECEIVED_AT_STATION');
    if (role === 'KITCHEN_OR_STORE_ADMIN' || isAdmin) {
      if (o.status === 'RECEIVED_AT_STATION' && isAdmin && !o.partnerId) out.push(
        <span key="a"><select value={pick[o.id] || ''} onChange={(e) => setPick({ ...pick, [o.id]: e.target.value })}>
          <option value="">Delivery partner…</option>{(couriers[o.stationId] || []).map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select>
          <button disabled={!pick[o.id]} onClick={() => call(o, 'assign', { partnerId: Number(pick[o.id]) })}>Assign</button></span>);
      else if (next && mine) out.push(<button key="n" onClick={() => setStatus(o, next)}>→ {next}</button>);
    }
    if (role === 'SERVICE_PARTNER' && o.status === 'OUT_FOR_DELIVERY') out.push(
      <span key="v"><input className="otp" maxLength={6} placeholder="OTP" value={otp[o.id] || ''} onChange={(e) => setOtp({ ...otp, [o.id]: e.target.value })} />
        <button onClick={() => call(o, 'verify-otp', { otp: otp[o.id] })}>Deliver</button></span>);
    if (role === 'PASSENGER' && o.status === 'OUT_FOR_DELIVERY') out.push(
      <span key="o"><button onClick={() => act(async () => { const r = await api.post(`/api/orders/${o.id}/otp`); setShown((s) => ({ ...s, [o.id]: r.data.otp })); })}>Show OTP</button> {shown[o.id] && <b className="code">{shown[o.id]}</b>}</span>);
    if (role !== 'SERVICE_PARTNER' && ['PLACED', 'ACCEPTED'].includes(o.status)) out.push(<button key="c" className="danger" onClick={() => call(o, 'cancel')}>Cancel</button>);
    out.push(<button key="h" onClick={() => setHist(o.id)}>History</button>);
    return out;
  };

  return (
    <>
      {user.role === 'PASSENGER' && <NewOrder onDone={load} />}
      <div className="bar"><h3>Orders</h3>
        <select value={type} onChange={(e) => { setType(e.target.value); setPage(0); }}><option value="">All</option><option>FOOD</option><option>GROCERY</option></select></div>
      {(err || msg) && <p className="err">{err || msg}</p>}
      {hist && <History kind="orders" id={hist} onClose={() => setHist(null)} />}
      <div className="scroll"><table>
        <thead><tr><th>#</th><th>Type</th><th>Items</th><th>Total ₹</th><th>Status</th><th>Partner</th><th>Actions</th></tr></thead>
        <tbody>{rows.map((o) => (
          <tr key={o.id}><td>{o.id}</td><td>{o.type}</td><td>{o.items.map((i) => `${i.qty}× #${i.productId}`).join(', ')}</td><td>{o.total}</td>
            <td><Badge s={o.status} /></td><td>{o.partnerId ?? '-'}</td><td className="actions">{actions(o)}</td></tr>))}</tbody>
      </table></div>
      <Pager page={page} setPage={setPage} totalPages={totalPages} />
    </>
  );
}
