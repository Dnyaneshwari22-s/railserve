import { useEffect, useState } from 'react';
import { api, getUser } from '../api';
import { Badge, History, Pager, useAct, useList, useStations } from '../ui';

const STATUSES = ['PENDING', 'ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'];
const CANCELLABLE = ['PENDING', 'ASSIGNED', 'ACCEPTED'];

export default function Bookings() {
  const user = getUser();
  const isAdmin = ['SUPER_ADMIN', 'STATION_ADMIN'].includes(user.role);
  const [status, setStatus] = useState('');
  const { rows, totalPages, page, setPage, load, err } = useList('/api/bookings', { status: status || undefined });
  const [msg, act] = useAct(load);
  const [, code] = useStations();
  const [partners, setPartners] = useState({}); // stationId -> coolies with busy flag
  const [pick, setPick] = useState({}), [otp, setOtp] = useState({}), [shown, setShown] = useState({});
  const [hist, setHist] = useState(null);

  useEffect(() => {
    if (!isAdmin) return;
    [...new Set(rows.map((r) => r.fromStationId))].forEach((id) =>
      api.get('/api/partners/available', { params: { stationId: id } }).then((r) => setPartners((p) => ({ ...p, [id]: r.data }))));
  }, [rows]); // eslint-disable-line react-hooks/exhaustive-deps

  const post = (id, path, body) => act(() => api.post(`/api/bookings/${id}/${path}`, body));
  const getOtp = (id) => act(async () => { const r = await api.post(`/api/bookings/${id}/otp`); setShown((s) => ({ ...s, [id]: r.data.otp })); });

  const actions = (b) => {
    const out = [];
    if (isAdmin && ['PENDING', 'ASSIGNED', 'ACCEPTED'].includes(b.status)) {
      const reassign = b.status !== 'PENDING';
      out.push(
        <span key="a">
          <select value={pick[b.id] || ''} onChange={(e) => setPick({ ...pick, [b.id]: e.target.value })}>
            <option value="">Coolie…</option>
            {(partners[b.fromStationId] || []).map((p) => <option key={p.id} value={p.id}>{p.name}{p.busy ? ' (busy)' : ''}</option>)}
          </select>
          <button disabled={!pick[b.id]} onClick={() => post(b.id, reassign ? 'reassign' : 'assign', { partnerId: Number(pick[b.id]) })}>{reassign ? 'Reassign' : 'Assign'}</button>
        </span>);
    }
    if (user.role === 'SERVICE_PARTNER') {
      if (b.status === 'ASSIGNED') out.push(<button key="ac" onClick={() => post(b.id, 'accept')}>Accept</button>);
      if (b.status === 'ACCEPTED') out.push(<button key="st" onClick={() => post(b.id, 'start')}>Start</button>);
      if (b.status === 'IN_PROGRESS') out.push(
        <span key="v"><input className="otp" maxLength={6} placeholder="OTP" value={otp[b.id] || ''} onChange={(e) => setOtp({ ...otp, [b.id]: e.target.value })} />
          <button onClick={() => post(b.id, 'verify-otp', { otp: otp[b.id] })}>Verify &amp; complete</button></span>);
    }
    if (user.role === 'PASSENGER' && b.status === 'IN_PROGRESS')
      out.push(<span key="o"><button onClick={() => getOtp(b.id)}>Show OTP</button> {shown[b.id] && <b className="code">{shown[b.id]}</b>}</span>);
    if (user.role !== 'SERVICE_PARTNER' && CANCELLABLE.includes(b.status)) out.push(<button key="c" className="danger" onClick={() => post(b.id, 'cancel')}>Cancel</button>);
    out.push(<button key="h" onClick={() => setHist(b.id)}>History</button>);
    return out;
  };

  return (
    <>
      <div className="bar">
        <h3>Bookings</h3>
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
          <option value="">All statuses</option>{STATUSES.map((s) => <option key={s}>{s}</option>)}
        </select>
      </div>
      {(err || msg) && <p className="err">{err || msg}</p>}
      {hist && <History kind="bookings" id={hist} onClose={() => setHist(null)} />}
      <div className="scroll"><table>
        <thead><tr><th>Code</th><th>Passenger</th><th>Train / date</th><th>Route</th><th>Luggage</th><th>₹</th><th>Status</th><th>Partner</th><th>Actions</th></tr></thead>
        <tbody>{rows.map((b) => (
          <tr key={b.id}>
            <td>{b.bookingCode}</td><td>{b.passengerName}</td><td>{b.trainNumber}<br />{b.serviceStart?.replace('T', ' ').slice(0, 16)}</td>
            <td>{code(b.fromStationId)} → {code(b.toStationId)}</td>
            <td>{b.luggageQty} × {b.luggageCategory}{b.wheelchair ? ' + wheelchair' : ''}</td><td>{b.charge}</td>
            <td><Badge s={b.status} /></td><td>{b.partnerId ?? '-'}</td><td className="actions">{actions(b)}</td>
          </tr>))}</tbody>
      </table></div>
      <Pager page={page} setPage={setPage} totalPages={totalPages} />
    </>
  );
}
