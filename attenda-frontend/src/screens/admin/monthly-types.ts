export type Group={classId:string;className:string;academicYear:number;grade:number;departmentName:string|null;majorName:string|null};
export type Slot={date:string;period:number;courseId:string;teacherId:string;roomId:string|null;online:boolean};
export type Lesson={date:string;period:number|null;lessonId:string;courseId:string;teacherId:string;roomId:string|null;subjectName:string;teacher:string;room:string|null;online:boolean;cancelled:boolean;isMakeup:boolean;attendanceState:string;start:string;finish:string};
export type Course={courseId:string;courseCode:string;subjectName:string;teacherId:string;roomId:string|null;students:number;typeName:string;requiredNumerator:number;requiredDenominator:number;uses:number;startsOn:string;endsOn:string};
export type Draft={revision:number;slots:Slot[]};
export type Board={
  name:string;courses:Course[];periods:{number:number;start:string;end:string}[];
  rooms:{roomId:string;name:string}[];teachers:{teacherId:string;name:string}[];
  defaults:{courseId:string;dayOfWeek:number;periodNo:number;roomId:string}[];
  draft:Draft;lessons:Lesson[];
  events:{eventName:string;startsOn:string;endsOn:string;noClasses:boolean}[];
};
