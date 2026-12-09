import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, errMsg } from '../api';
import { useStations } from '../ui';

const tomorrow = () => new Date(Date.now() + 864e5).toISOString().slice(0, 10);
const blank = { pnr: '1234567890', passengerName: '', trainNumber: '12951', journeyDate: tomorrow(), serviceTime: '10:00',
  fromStationId: 1, toStationId: 2, luggageQty: 1, luggageCategory: 'MEDIUM', wheelchair: false };

export default function NewBooking() {
  const [f, setF] = useState(blank);
  const [stations] = useStations();
  const [charge, setCharge] = useState(null);
  const [done, setDone] = useState(null);
  const [err, setErr] = useState('');
  const [key] = useState(() => crypto.randomUUID()); // idempotency key: double-clicks don't create two bookings
  const nav = useNavigate();
  const set = (k, num) => (e) => setF({ ...f, [k]: e.target.type === 'checkbox' ? e.target.checked : num ? Number(e.target.value) : e.target.value });

  useEffect(() => {
    api.get('/api/bookings/estimate', { params: { qty: f.luggageQty, category: f.luggageCategory, wheelchair: f.wheelchair } })
      .then((r) => setCharge(r.data)).catch(() => setCharge(null));
  }, [f.luggageQty, f.luggageCategory, f.wheelchair]);

  const submit = async (e) => {
    e.preventDefault();
    try { setDone((await api.post('/api/bookings', f, { headers: { 'Idempotency-Key': key } })).data); setErr(''); } catch (x) { setErr(errMsg(x)); }
  };

  if (done) return (
    <div className="card"><h3>Booking created</h3>
      <p>ID <b>{done.bookingCode}</b> · status {done.status} · charge ₹{done.charge}</p>
      <button onClick={() => nav('/bookings')}>View my bookings</button></div>);

  return (
    <form className="card grid" onSubmit={submit}>
      <h3>Book a coolie (dummy PNR)</h3>
      <label>PNR<input value={f.pnr} onChange={set('pnr')} /></label>
      <label>Passenger name<input value={f.passengerName} onChange={set('passengerName')} required /></label>
      <label>Train number<input value={f.trainNumber} onChange={set('trainNumber')} /></label>
      <label>Journey date<input type="date" value={f.journeyDate} onChange={set('journeyDate')} /></label>
      <label>Service time<input type="time" value={f.serviceTime} onChange={set('serviceTime')} /></label>
      <label>Boarding station<select value={f.fromStationId} onChange={set('fromStationId', true)}>{stations.map((s) => <option key={s.id} value={s.id}>{s.code} - {s.name}</option>)}</select></label>
      <label>Destination<select value={f.toStationId} onChange={set('toStationId', true)}>{stations.map((s) => <option key={s.id} value={s.id}>{s.code} - {s.name}</option>)}</select></label>
      <label>Luggage qty<input type="number" min="1" max="20" value={f.luggageQty} onChange={set('luggageQty', true)} /></label>
      <label>Category<select value={f.luggageCategory} onChange={set('luggageCategory')}>{['SMALL', 'MEDIUM', 'HEAVY'].map((c) => <option key={c}>{c}</option>)}</select></label>
      <label className="check"><input type="checkbox" checked={f.wheelchair} onChange={set('wheelchair')} /> Wheelchair assistance</label>
      <p><b>Estimated charge: ₹{charge ?? '…'}</b></p>
      {err && <p className="err">{err}</p>}
      <button>Confirm booking</button>
    </form>
  );
}
