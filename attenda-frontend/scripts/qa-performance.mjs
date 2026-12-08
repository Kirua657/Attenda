// Run only against the isolated local verification app. Uses fictional data.
import { chromium, request, expect } from '@playwright/test';
import fs from 'node:fs/promises';
import path from 'node:path';
const baseURL=process.env.PLAYWRIGHT_BASE_URL;
const password=process.env.ATTENDA_DEV_PASSWORD;
const output=process.env.ATTENDA_QA_OUTPUT;
if(!baseURL?.match(/^http:\/\/127\.0\.0\.1:13100$/)||!password||!output)throw new Error('Use the isolated app at 127.0.0.1:13100 and set verification credentials/output.');
async function login(api,id,secret=password){const csrf=await (await api.get('/api/auth/csrf')).json();const r=await api.post('/api/auth/login',{form:{loginId:id,password:secret},headers:{[csrf.headerName]:csrf.token}});if(r.status()!==200)throw new Error('Verification account login failed');}
async function call(api,method,url,data){const csrf=await (await api.get('/api/auth/csrf')).json();const r=await api.fetch(url,{method,data,headers:method==='GET'?{}:{[csrf.headerName]:csrf.token}});if(!r.ok())throw new Error(`${method} ${url}: ${r.status()} ${await r.text()}`);return r.json();}
const admin=await request.newContext({baseURL});const browser=await chromium.launch({channel:'chrome',headless:true});const clients=[];
try{
 await login(admin,'admin-demo');
 const tag=Date.now().toString(36);const date=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Tokyo'}).format(new Date());
 const teachers=await call(admin,'GET','/api/admin/teachers?pageSize=200');const teacher=teachers.items.find(r=>r.loginId==='teacher-demo');
 const subjects=await call(admin,'GET','/api/admin/subjects?pageSize=200');const subject=subjects.items.find(r=>r.subjectCode==='DEV-S1');
 const clazz=await call(admin,'POST','/api/admin/classes',{academicYear:Number(date.slice(0,4)),className:`負荷${tag}`,grade:1,isActive:true});
 const term=await call(admin,'POST','/api/admin/academic-terms',{academicYear:Number(date.slice(0,4)),termName:`負荷${tag}`,startsOn:date.slice(0,4)+'-01-01',endsOn:date.slice(0,4)+'-12-31'});
 const course=await call(admin,'POST','/api/admin/courses',{courseCode:`LOAD-${tag}`,subjectId:subject.id,termId:term.id,classId:clazz.id,teacherId:teacher.id,plannedTotalPeriods:1,requiredNumerator:2,requiredDenominator:3,lateConversionCount:3,earlyConversionCount:3,isActive:true});
 const simultaneous=process.env.ATTENDA_BURST==='1';
 for(let i=0;i<(simultaneous?30:50);i++){
  const studentNo=`L${tag}${String(i+1).padStart(2,'0')}`,loginId=`load-${tag}-${i+1}`;
  const s=await call(admin,'POST','/api/admin/students',{studentNo,displayName:`負荷検証 学生${i+1}`,loginId,password,studentState:'ENROLLED',isActive:true});
  await call(admin,'POST','/api/admin/class-memberships',{studentId:s.id,classId:clazz.id,attendanceNo:i+1,validFrom:date,validUntil:null});
  const api=await request.newContext({baseURL});await login(api,loginId);
  const changed = `Measure-${tag}-${i}-Login`;
  await call(api,'POST','/api/auth/password',{currentPassword:password,newPassword:changed});
  await login(api,loginId,changed);
  const csrf=await (await api.get('/api/auth/csrf')).json();clients.push({api,studentNo,csrf});
 }
 await call(admin,'POST','/api/admin/course-students/from-class',{courseId:course.id,classId:clazz.id,validFrom:date,validUntil:null,reason:'架空30人の負荷検証用'});
 const lesson=await call(admin,'POST','/api/admin/lessons',{courseId:course.id,timetableId:null,teacherId:teacher.id,classroomId:null,seatLayoutVersion:null,periodNo:'1',lessonDate:date,startsAt:new Date(Date.now()-60_000).toISOString(),endsAt:date+'T23:59:59+09:00' ,deliveryMode:'ONLINE',executionStatus:'PLANNED',isMakeup:false,makeupForLessonId:null,cancellationScope:null,cancellationNote:null,planTreatment:'COUNT'});
 const context=await browser.newContext({baseURL,viewport:{width:1440,height:1000}});await login(context.request,'teacher-demo');const page=await context.newPage();await page.goto(`/teacher/lessons/${lesson.id}`);await page.getByRole('button',{name:'基準を確定して受付開始',exact:true}).click();await expect(page.getByRole('img',{name:'学生の出席登録用QRコード'})).toBeVisible();const token=await page.getByTestId('qr-token').textContent();
 const measurements=await Promise.all(clients.map(async(c,i)=>{
  if(!simultaneous) await new Promise(resolve=>setTimeout(resolve,i*200));
  const start=performance.now();const r=await c.api.post('/api/student/attendances',{data:{qrToken:token},headers:{[c.csrf.headerName]:c.csrf.token}});const saved=performance.now();if(r.status()!==201)throw new Error(`Registration ${i+1} returned ${r.status()}`);
  await expect(page.getByRole('row').filter({hasText:c.studentNo})).toContainText('出席',{timeout:5000});return {registrationMs:saved-start,reflectionMs:performance.now()-saved};
 }));
 const times=measurements.map(x=>x.registrationMs).sort((a,b)=>a-b),p95=times[Math.ceil(times.length*.95)-1],maxReflection=Math.max(...measurements.map(x=>x.reflectionMs));
 const metrics={measuredAt:new Date().toISOString(),environment:'localhost isolated DB, Chrome headless, fictional students',students:clients.length,scheduledWindowMs:simultaneous?0:9800,registrationP95Ms:p95,registrationUnder3000:times.filter(t=>t<=3000).length,reflectionMaxMs:maxReflection,passed:p95<=3000&&maxReflection<=5000};
 await fs.mkdir(output,{recursive:true});await fs.writeFile(path.join(output,'performance.json'),JSON.stringify(metrics,null,2),'utf8');
 await page.getByRole('button',{name:'受付を終了',exact:true}).click();await page.getByRole('dialog').getByRole('button',{name:'受付を終了する'}).click();await page.getByRole('button',{name:'出席確定へ進む'}).click();await page.getByRole('button',{name:'出席を確定する',exact:true}).click();await page.screenshot({path:path.join(output,'performance-teacher-finalized.png'),fullPage:true});console.log(JSON.stringify(metrics));if(!metrics.passed)throw new Error('Performance target was not met');
}finally{await Promise.all(clients.map(c=>c.api.dispose()));await admin.dispose();await browser.close();}
