/**
 * Single frontend source of the Jira issue type / resolution vocabularies used by the filters.
 * The Java side keeps its own copies in JiraIssueCriteria (KNOWN_TYPES, KNOWN_RESOLUTIONS, markers):
 * keep both in sync.
 */

/** Filter value bucketing every issue type not listed in {@link ISSUE_TYPES}. */
export const OTHER_TYPES = '(others)';
/** Filter value bucketing every resolution not listed in {@link ISSUE_RESOLUTIONS}. */
export const OTHER_RESOLUTIONS = '(others)';
/** Explicit filter value for issues with no resolution (an empty value would be lost in the CSV encoding). */
export const NO_RESOLUTION = '(none)';
export const PULL_REQUEST_AVAILABLE_LABEL = 'pull-request-available';

/** Known Jira issue types. */
export const ISSUE_TYPES: readonly string[] = ['Bug', 'Improvement', 'New Feature', 'Story', 'Epic', 'Sub-task', 'Task', 'Umbrella', 'Question',
  'Wish', 'Test', 'Documentation', 'IT Help', 'Brainstorming', 'Dependency upgrade', 'Request',
  'Planned Work', 'Github Integration', 'RTC', 'Blog - New Blog Request'];

/** Known Jira resolutions (the {@link NO_RESOLUTION} marker is not part of this list). */
export const ISSUE_RESOLUTIONS: readonly string[] = ['Done', 'Fixed', 'Invalid', 'Incomplete', 'Cannot Reproduce', 'Works for Me', 'Not A Problem',
  "Won't Fix", "Won't Do", 'Later', 'Duplicate', 'Resolved', 'Not A Bug', 'Abandoned', 'Auto Closed',
  'WorkAround', 'Workaround', 'Implemented', 'Information Provided'];

export const KNOWN_TYPES: ReadonlySet<string> = new Set(ISSUE_TYPES);
export const KNOWN_RESOLUTIONS: ReadonlySet<string> = new Set([...ISSUE_RESOLUTIONS, NO_RESOLUTION]);
