-- Feedback button: from every page of the three tools a logged-in person reports a wish or a bug,
-- with the context of where it happened. Platform admins triage the reports. A report is deleted two
-- years after it was created (core.feedback.FeedbackRetention), the contact e-mail as soon as the
-- report is closed; deleting the account removes the link to it.
create table core.feedback (
    id            uuid primary key default gen_random_uuid(),
    org_id        uuid not null references core.organisation (id),
    user_id       uuid references core.app_user (id) on delete set null,
    kind          text not null check (kind in ('WISH', 'BUG')),
    text          text not null,
    tool          text not null check (tool in ('EXAMLENSE', 'LEARNINGGOALHUB', 'WORKSHOPPER')),
    page          text,
    course_id     uuid,
    user_agent    text,
    contact_email text,
    status        text not null default 'NEW' check (status in ('NEW', 'DONE', 'REJECTED')),
    created_at    timestamptz not null default now()
);
create index feedback_user on core.feedback (user_id, created_at);
create index feedback_created on core.feedback (created_at);

alter table core.feedback enable row level security;
create policy org_isolation on core.feedback to hestia_app
    using (org_id = nullif(current_setting('hestia.org_id', true), '')::uuid)
    with check (org_id = nullif(current_setting('hestia.org_id', true), '')::uuid);
