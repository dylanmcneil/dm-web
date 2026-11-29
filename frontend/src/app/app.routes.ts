import { Routes } from '@angular/router';
import { adminGuard } from './admin.guard';
import { Home } from './home/home';

const SITE = 'Dylan McNeil';

export const routes: Routes = [
  { path: '', component: Home, title: SITE },
  {
    path: 'blog',
    loadComponent: () => import('./blog/blog-list').then((m) => m.BlogList),
    title: `Blog · ${SITE}`,
  },
  {
    path: 'blog/:slug',
    loadComponent: () => import('./blog/blog-post').then((m) => m.BlogPost),
    title: `Blog · ${SITE}`,
  },
  {
    path: 'guestbook',
    loadComponent: () => import('./guestbook/guestbook').then((m) => m.Guestbook),
    title: `Guestbook · ${SITE}`,
  },
  {
    path: 'market',
    loadComponent: () => import('./market/market').then((m) => m.Market),
    title: `Market · ${SITE}`,
  },
  {
    path: 'changelog',
    loadComponent: () => import('./changelog/changelog').then((m) => m.Changelog),
    title: `Changelog · ${SITE}`,
  },
  {
    path: 'privacy',
    loadComponent: () => import('./privacy/privacy').then((m) => m.Privacy),
    title: `Privacy · ${SITE}`,
  },
  {
    path: 'performance',
    loadComponent: () => import('./performance/performance').then((m) => m.Performance),
    title: `Performance · ${SITE}`,
  },
  {
    path: 'login',
    loadComponent: () => import('./login/login').then((m) => m.Login),
    title: `Admin login · ${SITE}`,
  },
  {
    path: 'admin',
    canActivate: [adminGuard],
    children: [
      {
        path: '',
        loadComponent: () => import('./admin/dashboard').then((m) => m.Dashboard),
        title: `Admin · ${SITE}`,
      },
      {
        path: 'logs',
        loadComponent: () => import('./admin/logs').then((m) => m.Logs),
        title: `Logs · ${SITE}`,
      },
      {
        path: 'visitors',
        loadComponent: () => import('./admin/visitors').then((m) => m.Visitors),
        title: `Visitors · ${SITE}`,
      },
      {
        path: 'journeys',
        loadComponent: () => import('./admin/journeys').then((m) => m.Journeys),
        title: `Journeys · ${SITE}`,
      },
      {
        path: 'journeys/:visit',
        loadComponent: () => import('./admin/journey').then((m) => m.JourneyPage),
        title: `Journey · ${SITE}`,
      },
      {
        path: 'metrics',
        loadComponent: () => import('./admin/metrics').then((m) => m.Metrics),
        title: `Metrics · ${SITE}`,
      },
      {
        path: 'posts/new',
        loadComponent: () => import('./admin/post-editor').then((m) => m.PostEditor),
        title: `New post · ${SITE}`,
      },
      {
        path: 'posts/:id',
        loadComponent: () => import('./admin/post-editor').then((m) => m.PostEditor),
        title: `Edit post · ${SITE}`,
      },
    ],
  },
  {
    path: '**',
    loadComponent: () => import('./not-found/not-found').then((m) => m.NotFound),
    title: `Page not found · ${SITE}`,
  },
];
