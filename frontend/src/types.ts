export type CaseStatus = 'OPEN'|'MATCHING'|'OUTREACH'|'AWAITING_APPROVAL'|'NEEDS_REVIEW'|'ASSIGNED'|'ESCALATED';
export type Caregiver = {id:string; name:string; initials:string; color:string; skills:string[]; distance:number; score:number; availability:string; eligible:boolean; reason?:string; response?:'ACCEPT'|'DECLINE'|'PENDING'};
export type Event = {id:string; at:string; title:string; detail:string; actor:string; type:'system'|'human'|'message'|'ai'};
export type RecoveryCase = {id:string; shiftId:string; client:string; initials:string; location:string; date:string; time:string; needs:string[]; status:CaseStatus; cancelledBy:string; deadline:string; careType:string; assignedTo?:string; candidates:Caregiver[]; events:Event[]; briefing?:string; policyCitation?:string};
export type Policy = {id:string; title:string; version:string; status:'ACTIVE'|'DRAFT'|'RETIRED'; updated:string; sections:number; description:string};
