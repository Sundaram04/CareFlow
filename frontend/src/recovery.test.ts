import { describe, expect, it } from 'vitest';
import { agencyDate, caseActions } from './recovery';

describe('recovery controls', () => {
  const now = Date.parse('2026-12-14T18:00:00Z');
  const awaiting = { status: 'AWAITING_APPROVAL', deadlineAt: '2026-12-14T19:00:00Z' };

  it('requires a delivered offer for replies and a confirmed offer for approval', () => {
    expect(caseActions(awaiting, { status: 'QUEUED' }, now)).toEqual({ reply: false, approve: false });
    expect(caseActions(awaiting, { status: 'NEEDS_REVIEW' }, now)).toEqual({ reply: true, approve: false });
    expect(caseActions(awaiting, { status: 'ACCEPTED' }, now)).toEqual({ reply: false, approve: true });
  });

  it('closes actions at the deadline and after escalation', () => {
    expect(caseActions(awaiting, { status: 'ACCEPTED' }, Date.parse(awaiting.deadlineAt)).approve).toBe(false);
    expect(caseActions({ ...awaiting, status: 'ESCALATED' }, { status: 'DELIVERED' }, now).reply).toBe(false);
  });

  it('formats scheduled times in the agency zone', () => {
    expect(agencyDate('2026-12-14T18:00:00Z', 'America/Los_Angeles')).toContain('10:00 AM PST');
    expect(agencyDate('2026-12-14T18:00:00Z', 'America/New_York')).toContain('1:00 PM EST');
  });
});
