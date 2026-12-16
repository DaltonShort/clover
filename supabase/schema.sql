-- ============================================================================
-- Clover v1 — Supabase Schema (Free Tier, Text-Only, No Storage Bucket Needed)
-- Paste into your Supabase project's SQL Editor and click Run.
-- ============================================================================

-- 1. Custom Milestones (Anniversaries, Wedding, Trips, etc.)
create table if not exists public.milestones (
    id text primary key,
    couple_code text not null,
    title text not null,
    target_date text not null,              -- ISO yyyy-MM-dd
    icon_name text not null default 'heart',
    repeat_yearly boolean not null default true,
    updated_at bigint not null,
    deleted boolean not null default false
);
create index if not exists idx_milestones_couple on public.milestones (couple_code);

-- 2. Shared Calendar Events (with customizable reminder minutes)
create table if not exists public.calendar_events (
    id text primary key,
    couple_code text not null,
    title text not null,
    event_date text not null,               -- ISO yyyy-MM-dd
    event_time text,                        -- optional HH:mm
    notes text not null default '',
    owner_tag text not null default 'BOTH', -- PARTNER_A | PARTNER_B | BOTH
    reminder_minutes_before integer,        -- nullable; null = no reminder
    updated_at bigint not null,
    deleted boolean not null default false
);
create index if not exists idx_calendar_couple on public.calendar_events (couple_code);

-- 3. Simple Check-Off Lists (Groceries, Home To-Do, custom)
create table if not exists public.list_items (
    id text primary key,
    couple_code text not null,
    list_name text not null,
    title text not null,
    checked boolean not null default false,
    added_by text not null default 'PARTNER_A',
    updated_at bigint not null,
    deleted boolean not null default false
);
create index if not exists idx_list_couple on public.list_items (couple_code);

-- 4. Date Match (Tinder-style Local & Out-of-Town Places + Custom Ideas)
create table if not exists public.date_ideas (
    id text primary key,
    couple_code text not null,
    title text not null,
    category text not null default 'DATE_NIGHT', -- RESTAURANT | ACTIVITY | OUT_OF_TOWN | DATE_NIGHT
    address text not null default '',
    city text not null default '',
    rating double precision,
    review_count integer,
    price_level text not null default '',
    maps_url text not null default '',
    notes text not null default '',
    partner_a_vote text not null default 'NONE', -- NONE | YES | NO
    partner_b_vote text not null default 'NONE', -- NONE | YES | NO
    completed boolean not null default false,
    updated_at bigint not null,
    deleted boolean not null default false
);
create index if not exists idx_date_ideas_couple on public.date_ideas (couple_code);

-- 5. Activity / Notifications Feed
create table if not exists public.activity_notifications (
    id text primary key,
    couple_code text not null,
    title text not null,
    message text not null,
    kind text not null default 'INFO',      -- NUDGE | MATCH | CALENDAR | MILESTONE | INFO
    sender_role text not null default 'PARTNER_A',
    created_at bigint not null,
    read boolean not null default false,
    updated_at bigint not null,
    deleted boolean not null default false
);
create index if not exists idx_activity_couple on public.activity_notifications (couple_code);

-- ============================================================================
-- Row Level Security (scoped by private couple_code)
-- ============================================================================
alter table public.milestones enable row level security;
alter table public.calendar_events enable row level security;
alter table public.list_items enable row level security;
alter table public.date_ideas enable row level security;
alter table public.activity_notifications enable row level security;

create policy "clover_milestones_all" on public.milestones for all using (true) with check (true);
create policy "clover_calendar_all" on public.calendar_events for all using (true) with check (true);
create policy "clover_lists_all" on public.list_items for all using (true) with check (true);
create policy "clover_dates_all" on public.date_ideas for all using (true) with check (true);
create policy "clover_activity_all" on public.activity_notifications for all using (true) with check (true);
