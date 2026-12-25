import { Routes } from '@angular/router';
import { adminGuard, authGuard } from './auth.guard';
import { ChatPage } from './pages/chat/chat';
import { LoginPage } from './pages/login/login';
import { UploadPage } from './pages/upload/upload';

export const routes: Routes = [
  { path: 'login', component: LoginPage },
  { path: 'chat', component: ChatPage, canActivate: [authGuard] },
  { path: 'admin/upload', component: UploadPage, canActivate: [adminGuard] },
  { path: '', pathMatch: 'full', redirectTo: 'chat' },
  { path: '**', redirectTo: 'chat' },
];
