import type { Case, Offer } from './api';

export function caseActions(recovery: Pick<Case, 'status' | 'deadlineAt'>, offer: Pick<Offer, 'status'>, now = Date.now()) {
  if (['ASSIGNED', 'ESCALATED'].includes(recovery.status) || Date.parse(recovery.deadlineAt) <= now) {
    return { reply: false, approve: false };
  }
  return {
    reply: ['DELIVERED', 'NEEDS_REVIEW'].includes(offer.status),
    approve: recovery.status === 'AWAITING_APPROVAL' && offer.status === 'ACCEPTED',
  };
}

export function agencyDate(value: string, timeZone: string) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  return new Intl.DateTimeFormat('en-US', {
    month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit', timeZone, timeZoneName: 'short',
  }).format(date);
}
