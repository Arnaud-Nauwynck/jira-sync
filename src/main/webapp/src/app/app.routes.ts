import { Routes } from '@angular/router';

/*
 * Every page is lazy-loaded (loadComponent), so each page and its heavy dependencies
 * (ag-grid usage, Highcharts-angular for the chart pages) live in their own chunk instead of the
 * initial bundle. Route configs keep their path, so SearchPageRouteReuseStrategy is unaffected.
 */
export const routes: Routes = [
  // Home: the root URL and the navbar logo/Home link land on the issues search
  {path:'', pathMatch: 'full', redirectTo: 'issues'},

  // Jira
  {path:'issues', loadComponent: () => import('./jira/issues-search-page/issues-search-page').then(m => m.IssuesSearchPage)},
  {path:'issues-timeline', loadComponent: () => import('./jira/issues-timeline-page/issues-timeline-page.component').then(m => m.IssuesTimelinePage)},
  {path:'issues-board', loadComponent: () => import('./jira/issues-count-page/issues-count-page').then(m => m.IssuesBoardPage)},
  {path:'issue/:key', loadComponent: () => import('./jira/issue-details/issue-details').then(m => m.IssueDetailsPage)},
  {path:'user-issue-stats', loadComponent: () => import('./jira/user-issue-stat-list-page/user-issue-stat-list-page.component').then(m => m.UserIssueStatListPage)},

  // Github Pull-Request
  {path:'github-pull-requests', loadComponent: () => import('./github/github-pr-search-page/github-pr-search-page').then(m => m.GithubPrSearchPage)},
  {path:'github-pull-request/:number', loadComponent: () => import('./github/github-pr-details-page/github-pr-details').then(m => m.GithubPrDetailsPage)},
  {path:'user-pr-stats', loadComponent: () => import('./github/user-pr-stat-list-page/user-pr-stat-list-page.component').then(m => m.UserPrStatListPage)},
  {path:'pr-distribution-chart', loadComponent: () => import('./github/pr-distribution-chart-page/pr-distribution-chart-page.component').then(m => m.PrDistributionChartPage)},
  {path:'github-rate-limit', loadComponent: () => import('./github/github-rate-limit-page/github-rate-limit-page.component').then(m => m.GithubRateLimitPage)},

  // Mailing List
  {path:'mailing-list', loadComponent: () => import('./mailing-list/mail-message-search-page/mail-message-search-page').then(m => m.MailMessageSearchPage)},
  {path:'mailing-list-message/:messageId', loadComponent: () => import('./mailing-list/mail-message-details-page/mail-message-details-page.component').then(m => m.MailMessageDetailsPage)},
  {path:'user-mail-message-stats', loadComponent: () => import('./mailing-list/user-mail-message-stat-list-page/user-mail-message-stat-list-page.component').then(m => m.UserMailMessageStatListPage)},

  // Statistics
  {path:'user-activity-chart', loadComponent: () => import('./user-activity-chart-page/user-activity-chart-page.component').then(m => m.UserActivityChartPage)},

  // Misc
  {path:'sources-sync', loadComponent: () => import('./sources-sync-page/sources-sync.component').then(m => m.SourcesSyncPage)},
  {path:'event-log', loadComponent: () => import('./event-log/event-log-page/event-log-page').then(m => m.EventLogPage)},
  {path:'claude-code-running-batches', loadComponent: () => import('./claude/claude-code-running-batches-page/claude-code-running-batches-page').then(m => m.ClaudeCodeRunningBatchesPage)},
  {path:'claude-code-batches', loadComponent: () => import('./claude/claude-code-batches-page/claude-code-batches-page').then(m => m.ClaudeCodeBatchesPage)},
  {path:'about', loadComponent: () => import('./about-page/about-page.component').then(m => m.AboutPage)},

  // Unknown URL: back to the issues search instead of an empty page
  {path:'**', redirectTo: 'issues'},
];
