pragma foreign_keys = on;

create table if not exists clients (
    id integer primary key autoincrement,
    vk_user_id integer not null unique,
    first_name text,
    last_name text,
    phone text,
    email text,
    city text default 'Сочи',
    created_at text not null default current_timestamp,
    updated_at text not null default current_timestamp
);

create table if not exists managers (
    id integer primary key autoincrement,
    vk_user_id integer not null unique,
    full_name text not null,
    role text not null check (role in ('ADMIN', 'MANAGER')),
    active integer not null default 1 check (active in (0, 1)),
    created_at text not null default current_timestamp
);

create table if not exists categories (
    id integer primary key autoincrement,
    name text not null,
    slug text not null unique,
    description text,
    active integer not null default 1 check (active in (0, 1)),
    created_at text not null default current_timestamp
);

create table if not exists products (
    id integer primary key autoincrement,
    category_id integer not null references categories(id) on delete restrict,
    name text not null,
    product_type text not null check (product_type in ('FURNITURE', 'MDF_FACADE', 'ACRYLIC_STONE', 'SERVICE')),
    description text,
    price_note text,
    active integer not null default 1 check (active in (0, 1)),
    created_at text not null default current_timestamp
);

create table if not exists requests (
    id integer primary key autoincrement,
    request_number text not null unique,
    client_id integer not null references clients(id) on delete restrict,
    manager_id integer references managers(id) on delete set null,
    category_id integer references categories(id) on delete set null,
    product_id integer references products(id) on delete set null,
    source text not null default 'VK_BOT' check (source in ('VK_BOT', 'PHONE', 'ADMIN')),
    status text not null default 'NEW' check (
        status in ('NEW', 'IN_PROGRESS', 'NEED_INFO', 'CALCULATION', 'AGREED', 'IN_PRODUCTION', 'DONE', 'CANCELLED')
    ),
    description text,
    phone text,
    created_at text not null default current_timestamp,
    updated_at text not null default current_timestamp,
    closed_at text
);

create table if not exists status_history (
    id integer primary key autoincrement,
    request_id integer not null references requests(id) on delete cascade,
    old_status text,
    new_status text not null,
    changed_by_manager_id integer references managers(id) on delete set null,
    comment text,
    changed_at text not null default current_timestamp
);

create table if not exists messages (
    id integer primary key autoincrement,
    client_id integer references clients(id) on delete set null,
    request_id integer references requests(id) on delete set null,
    direction text not null check (direction in ('INBOUND', 'OUTBOUND', 'SYSTEM')),
    message_text text,
    created_at text not null default current_timestamp
);

create table if not exists vk_bot_sessions (
    vk_user_id integer primary key,
    state text not null default 'MAIN_MENU',
    context_json text not null default '{}',
    updated_at text not null default current_timestamp
);

create table if not exists admin_audit_log (
    id integer primary key autoincrement,
    manager_id integer references managers(id) on delete set null,
    action text not null,
    details text,
    created_at text not null default current_timestamp
);

create index if not exists idx_requests_status on requests(status);
create index if not exists idx_requests_client_id on requests(client_id);
create index if not exists idx_requests_created_at on requests(created_at);
create index if not exists idx_messages_client_id on messages(client_id);
