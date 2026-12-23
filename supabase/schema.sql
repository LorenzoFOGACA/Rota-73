-- Rota 73: esquema inicial no Supabase (PostgreSQL)
-- Execute este arquivo no SQL Editor do projeto Supabase.

create extension if not exists pgcrypto;

create table if not exists public.itens (
    id uuid primary key default gen_random_uuid(),
    comanda integer not null check (comanda between 1 and 24),
    nome text not null,
    preco numeric(10,2) not null default 0 check (preco >= 0),
    qtd integer not null default 1 check (qtd > 0),
    opcoes text[] not null default '{}',
    adicionais text[] not null default '{}',
    obs text not null default '',
    status text not null default 'aberto',
    origem text not null default 'celular',
    criado_em bigint not null default (extract(epoch from now()) * 1000)::bigint
);

create index if not exists itens_status_comanda_idx on public.itens (status, comanda);
create index if not exists itens_criado_em_idx on public.itens (criado_em);

create table if not exists public.adicionais (
    id uuid primary key default gen_random_uuid(),
    categoria text not null check (categoria in ('comidas', 'bebidas')),
    nome text not null,
    preco numeric(10,2) not null default 0 check (preco >= 0),
    ativo boolean not null default true,
    ordem integer not null default 0,
    constraint adicionais_categoria_nome_unique unique (categoria, nome)
);

create index if not exists adicionais_ativos_idx on public.adicionais (ativo, categoria, ordem);

-- Somente o e-mail do proprietário pode usar o app.
-- Antes de executar, substitua EMAIL_DO_PROPRIETARIO_AQUI pelo e-mail
-- exato da conta criada em Authentication > Users.
alter table public.itens enable row level security;
alter table public.adicionais enable row level security;

grant usage on schema public to authenticated;
grant select, insert, update, delete on public.itens to authenticated;
grant select on public.adicionais to authenticated;

drop policy if exists "Acesso autenticado aos itens" on public.itens;
create policy "Acesso autenticado aos itens"
    on public.itens for all to authenticated
    using ((auth.jwt() ->> 'email') = 'EMAIL_DO_PROPRIETARIO_AQUI')
    with check ((auth.jwt() ->> 'email') = 'EMAIL_DO_PROPRIETARIO_AQUI');

drop policy if exists "Leitura autenticada dos adicionais" on public.adicionais;
create policy "Leitura autenticada dos adicionais"
    on public.adicionais for select to authenticated
    using ((auth.jwt() ->> 'email') = 'EMAIL_DO_PROPRIETARIO_AQUI');

-- Não há política para anon: chamadas sem login não recebem acesso às tabelas.
