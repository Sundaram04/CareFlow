import type {RecoveryCase, Policy} from './types';

export const cases:RecoveryCase[] = [
 {id:'RC-1042',shiftId:'SH-2087',client:'Eleanor Price',initials:'EP',location:'North Oakland',date:'Today, Dec 14',time:'2:00 PM – 6:00 PM',needs:['Mobility support','Meal preparation'],status:'AWAITING_APPROVAL',cancelledBy:'Maya Chen',deadline:'1:15 PM',careType:'Personal care',briefing:'Two caregivers confirmed availability. Jordan Lee meets both required skills and has the shortest travel distance. Coordinator approval is required before assignment.',policyCitation:'Coverage Playbook v2.1 · § 3.2',candidates:[
  {id:'CG-01',name:'Jordan Lee',initials:'JL',color:'lavender',skills:['Mobility support','Meal preparation'],distance:2.4,score:96,availability:'Available now',eligible:true,response:'ACCEPT'},
  {id:'CG-02',name:'Sam Rivera',initials:'SR',color:'peach',skills:['Mobility support','Meal preparation'],distance:4.8,score:89,availability:'Available now',eligible:true,response:'ACCEPT'},
  {id:'CG-03',name:'Avery Brooks',initials:'AB',color:'mint',skills:['Mobility support','Meal preparation'],distance:6.1,score:82,availability:'Available now',eligible:true,response:'PENDING'},
  {id:'CG-04',name:'Taylor Reed',initials:'TR',color:'blue',skills:['Meal preparation'],distance:1.8,score:0,availability:'Available now',eligible:false,reason:'Missing mobility support qualification'}
 ],events:[
  {id:'e1',at:'12:24 PM',title:'Shift cancelled',detail:'Maya Chen reported she cannot attend the scheduled visit.',actor:'Maya Chen',type:'human'},
  {id:'e2',at:'12:24 PM',title:'Recovery case opened',detail:'Eligibility screening started for shift SH-2087.',actor:'CareFlow',type:'system'},
  {id:'e3',at:'12:25 PM',title:'3 eligible caregivers found',detail:'One caregiver was excluded due to a missing qualification.',actor:'Matching engine',type:'system'},
  {id:'e4',at:'12:27 PM',title:'Outreach sent',detail:'Offers delivered through the demo messaging simulator.',actor:'Outreach agent',type:'message'},
  {id:'e5',at:'12:32 PM',title:'Two caregivers confirmed',detail:'Jordan Lee and Sam Rivera accepted. Awaiting coordinator decision.',actor:'CareFlow',type:'ai'}
 ]},
 {id:'RC-1041',shiftId:'SH-2086',client:'Arthur Williams',initials:'AW',location:'Berkeley',date:'Today, Dec 14',time:'4:00 PM – 8:00 PM',needs:['Companionship'],status:'OUTREACH',cancelledBy:'Chris Morgan',deadline:'2:45 PM',careType:'Companion care',candidates:[{id:'CG-05',name:'Nina Patel',initials:'NP',color:'mint',skills:['Companionship'],distance:3.2,score:91,availability:'Available',eligible:true,response:'PENDING'}],events:[{id:'x1',at:'12:03 PM',title:'Recovery case opened',detail:'Outreach to eligible caregivers is in progress.',actor:'CareFlow',type:'system'}]},
 {id:'RC-1038',shiftId:'SH-2079',client:'Rosa Martinez',initials:'RM',location:'Emeryville',date:'Tomorrow, Dec 15',time:'9:00 AM – 1:00 PM',needs:['Dementia care'],status:'ESCALATED',cancelledBy:'Morgan Davis',deadline:'Today, 1:00 PM',careType:'Specialized care',candidates:[],events:[{id:'y1',at:'11:18 AM',title:'Escalated to coordinator',detail:'No qualified caregiver is available in the required window.',actor:'CareFlow',type:'system'}]},
 {id:'RC-1034',shiftId:'SH-2064',client:'Henry Thompson',initials:'HT',location:'Piedmont',date:'Yesterday, Dec 13',time:'10:00 AM – 2:00 PM',needs:['Mobility support'],status:'ASSIGNED',cancelledBy:'Alex Kim',deadline:'Yesterday, 9:00 AM',careType:'Personal care',assignedTo:'Nina Patel',candidates:[],events:[{id:'z1',at:'8:54 AM',title:'Replacement approved',detail:'Nina Patel assigned by a coordinator.',actor:'Dana Miller',type:'human'}]}
];

export const policies:Policy[] = [
 {id:'POL-01',title:'Shift Coverage Playbook',version:'2.1',status:'ACTIVE',updated:'Dec 10, 2026',sections:12,description:'Candidate outreach, response windows, and coordinator escalation.'},
 {id:'POL-02',title:'Caregiver Qualification Guide',version:'1.4',status:'ACTIVE',updated:'Dec 8, 2026',sections:8,description:'Required skills and qualification review for visit types.'},
 {id:'POL-03',title:'After-hours Escalation',version:'1.0',status:'DRAFT',updated:'Dec 12, 2026',sections:5,description:'Draft rules for urgent cases outside office hours.'}
];
