import { useEffect, useState } from 'react';
import { api, errMsg } from '../api';
import { useStations } from '../ui';

const Stat = ({ label, value }) => <div className="stat"><small>{label}</small><b>{value}</b></div>;
const Counts = ({ title, data }) => (
  <div className="card"><b>{title}</b>
    <div className="stats">{Object.entries(data).map(([k, v]) => <Stat key={k} label={k} value={v} />)}</div>
  </div>
);

export default function Dashboard() {
  const [d, setD] = useState(null);
  const [err, setErr] = useState('');
  const [, code] = useStations();
  useEffect(() => { api.get('/api/admin/dashboard').then((r) => setD(r.data)).catch((e) => setErr(errMsg(e))); }, []);
  if (err) return <p className="err">{err}</p>;
  if (!d) return <p>Loading…</p>;
  const b = d.bookingsByStatus;
  return (
    <>
      <div className="stats">
        <Stat label="Total bookings" value={d.totalBookings} />
        <Stat label="Total orders" value={d.totalOrders} />
        <Stat label="Service earnings (₹)" value={d.serviceEarnings} />
        <Stat label="Sales (₹)" value={d.sales} />
      </div>
      <Counts title="Bookings: pending / assigned / in-progress / completed"
        data={{ PENDING: b.PENDING, ASSIGNED: b.ASSIGNED, IN_PROGRESS: b.IN_PROGRESS, COMPLETED: b.COMPLETED }} />
      <Counts title="Food and grocery orders by status" data={d.ordersByStatus} />
      <div className="card"><b>Bookings by station</b>
        <div className="stats">{Object.entries(d.bookingsByStation).map(([id, n]) => <Stat key={id} label={code(Number(id))} value={n} />)}</div>
      </div>
      <div className="card"><b>Service partner availability</b>
        <div className="scroll"><table><thead><tr><th>Name</th><th>Type</th><th>Station</th><th>Status</th></tr></thead>
          <tbody>{d.partners.map((p) => <tr key={p.id}><td>{p.name}</td><td>{p.type}</td><td>{code(p.stationId)}</td>
            <td>{p.busy ? 'Busy' : 'Free'}</td></tr>)}</tbody></table></div>
      </div>
    </>
  );
}
