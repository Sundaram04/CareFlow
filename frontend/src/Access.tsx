import { useEffect, useState, type FormEvent } from 'react';
import { api, type Caregiver, type Directory, type Invitation, type Member, type Role, type State } from './api';

export const roleNames: Record<Role, string> = {
  ADMIN: 'Agency Admin', COORDINATOR: 'Coordinator', CAREGIVER: 'Caregiver',
};

function value(form: FormData, name: string) { return String(form.get(name) || ''); }
function message(error: unknown) { return error instanceof Error ? error.message : 'The access request failed'; }

export function AccountForm({ invite, initialWorkspace, busy, run, onComplete }: {
  invite: string; initialWorkspace: string; busy: boolean;
  run: (task: () => Promise<State>, notice: string) => Promise<State | undefined>;
  onComplete: () => void;
}) {
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const password = value(data, 'password');
    const next = invite
      ? await run(() => api.accept(invite, password), 'Invitation accepted.')
      : await run(() => api.signIn(value(data, 'workspace').trim(), value(data, 'username').trim(), password), 'Signed in.');
    if (next) onComplete();
  }

  return <section className="panel access-panel"><h2>{invite ? 'Accept workspace invitation' : 'Sign in to a workspace'}</h2>
    <p>{invite ? 'Choose a password for your invited account. The link can only be used once.' : 'Use the workspace ID and username from your invitation.'}</p>
    <form className="access-form" onSubmit={submit}>
      {!invite && <>
        <label>Workspace ID<input name="workspace" defaultValue={initialWorkspace} required autoComplete="off" /></label>
        <label>Username<input name="username" autoComplete="username" required /></label>
      </>}
      <label>Password<input name="password" type="password" minLength={12} maxLength={72} required
        autoComplete={invite ? 'new-password' : 'current-password'} /></label>
      <button className="primary" disabled={busy}>{invite ? 'Accept invitation' : 'Sign in'}</button>
    </form>
  </section>;
}

function RoleFields({ role, onRole, caregivers, selection }: {
  role: Role; onRole: (role: Role) => void; caregivers: Caregiver[]; selection?: string | null;
}) {
  return <>
    <label>Role<select name="role" value={role} onChange={event => onRole(event.target.value as Role)}>
      {Object.entries(roleNames).map(([key, name]) => <option key={key} value={key}>{name}</option>)}
    </select></label>
    {role === 'CAREGIVER' && <label>Caregiver record<select name="caregiver" required defaultValue={selection ?? ''}>
      <option value="">Choose caregiver</option>
      {caregivers.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
    </select></label>}
  </>;
}

function EditRole({ member, caregivers, busy, save }: {
  member: Member; caregivers: Caregiver[]; busy: boolean; save: (role: Role, caregiverId: string | null) => Promise<void>;
}) {
  const [role, setRole] = useState(member.role);
  return <details className="access-edit"><summary>Change role</summary>
    <form className="access-form" onSubmit={event => {
      event.preventDefault();
      const data = new FormData(event.currentTarget);
      void save(role, value(data, 'caregiver') || null);
    }}>
      <RoleFields role={role} onRole={setRole} caregivers={caregivers} selection={member.caregiverId} />
      <button className="primary" disabled={busy}>Save role</button>
    </form>
  </details>;
}

export function AccessPanel({ state, date }: { state: State; date: (value: string) => string }) {
  const [directory, setDirectory] = useState<Directory>();
  const [invitation, setInvitation] = useState<Invitation>();
  const [role, setRole] = useState<Role>('COORDINATOR');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  useEffect(() => {
    let stale = false;
    void api.members().then(result => { if (!stale) setDirectory(result); })
      .catch(problem => { if (!stale) setError(message(problem)); });
    return () => { stale = true; };
  }, []);

  async function run(task: () => Promise<Directory>, success: string) {
    setBusy(true);
    setError('');
    setNotice('');
    try { setDirectory(await task()); setNotice(success); }
    catch (problem) { setError(message(problem)); }
    finally { setBusy(false); }
  }

  const assigned = directory?.members.filter(item => item.status !== 'REVOKED').map(item => item.caregiverId) || [];
  const selectable = state.caregivers.filter(item => !assigned.includes(item.id));
  const inviteUrl = invitation ? `${window.location.origin}/#invite=${invitation.token}` : '';
  const workspaceLink = `${window.location.origin}/#workspace=${state.agency.id}`;

  return <>
    <div className="heading compact"><h1>Agency access</h1><p>Invite team members and manage their permissions.</p></div>
    {error && <div className="alert" role="alert">{error}</div>}
    {notice && <div className="notice" role="status">{notice}</div>}
    <section className="panel access-panel"><h2>Invite a team member</h2>
      <form className="access-form" onSubmit={event => {
        event.preventDefault();
        const form = event.currentTarget;
        const data = new FormData(form);
        void run(async () => {
          const next = await api.invite(value(data, 'name').trim(), value(data, 'username').trim().toLowerCase(), role,
            value(data, 'caregiver') || null);
          setInvitation(next);
          form.reset();
          return api.members();
        }, 'Invitation created. Share the one-time link with the intended person.');
      }}>
        <label>Display name<input name="name" maxLength={100} required /></label>
        <label>Username<input name="username" minLength={3} maxLength={48} pattern="[A-Za-z0-9._\-]+" required /></label>
        <RoleFields role={role} onRole={setRole} caregivers={selectable} />
        <button className="primary" disabled={busy || !directory}>Create invitation</button>
      </form>
      {invitation && <div className="access-links">
        <label>Invitation link<input readOnly value={inviteUrl} onFocus={event => event.target.select()} /></label>
        <p>Expires {date(invitation.expiresAt)}. Open it in a separate browser session to join as {invitation.member.username}.</p>
        <label>Returning sign-in link<input readOnly value={workspaceLink} onFocus={event => event.target.select()} /></label>
      </div>}
    </section>
    <section className="panel access-panel"><h2>Members</h2>
      {!directory && !error && <p>Loading members.</p>}
      <ul className="access-list">{directory?.members.map(member => <li key={`${member.id}:${member.role}`}>
        <div><strong>{member.name}</strong><small>{member.username} · {roleNames[member.role]} · {member.status.toLowerCase()}</small></div>
        {!member.demoPersona && member.id !== state.principal?.id && member.status !== 'REVOKED' && <div className="access-actions">
          {member.status === 'ACTIVE' && <EditRole member={member} busy={busy}
            caregivers={state.caregivers.filter(item => item.id === member.caregiverId || !assigned.includes(item.id))}
            save={(next, caregiver) => run(() => api.memberRole(member.id, next, caregiver), 'Role updated.')} />}
          <button className="row-action" disabled={busy} onClick={() => void run(() => api.revoke(member.id), 'Access revoked.')}>
            {member.status === 'PENDING' ? 'Revoke invitation' : 'Revoke access'}
          </button>
        </div>}
      </li>)}</ul>
    </section>
    <section className="panel access-panel"><h2>Access activity</h2>
      <ul className="access-list">{directory?.events.map((event, index) => <li key={event.at + index}>
        <div><strong>{event.action.toLowerCase().replaceAll('_', ' ')} · {event.subject}</strong>
          <small>{event.actor} · {date(event.at)}</small></div>
      </li>)}</ul>
      {directory?.events.length === 0 && <p>No access changes yet.</p>}
    </section>
  </>;
}
