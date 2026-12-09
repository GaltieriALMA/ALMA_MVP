BEGIN;

CREATE TABLE public.alma_research_runs (
    id uuid PRIMARY KEY,
    owner_id text NOT NULL,
    started_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    status text NOT NULL DEFAULT 'started',
    encrypted_report text,

    CHECK (length(owner_id) BETWEEN 1 AND 128),
    CHECK (status IN (
        'started', 'researched', 'unverified', 'failed'
    )),
    CHECK (
        (status = 'started') = (finished_at IS NULL)
    ),
    CHECK (
        (status = 'researched') =
        (encrypted_report IS NOT NULL)
    ),
    CHECK (
        encrypted_report IS NULL OR
        encrypted_report LIKE 'ALMAR1:%'
    )
);

CREATE INDEX alma_research_owner_idx
ON public.alma_research_runs (owner_id, started_at);

CREATE INDEX alma_research_date_idx
ON public.alma_research_runs (started_at);

ALTER TABLE public.alma_research_runs
ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.alma_research_runs
FROM PUBLIC, anon, authenticated, service_role;

GRANT SELECT, INSERT, UPDATE
ON public.alma_research_runs TO service_role;


CREATE FUNCTION public.alma_research_reserve(
    p_run_id uuid,
    p_owner_id text,
    p_daily_limit integer,
    p_monthly_limit integer
)
RETURNS boolean
LANGUAGE plpgsql
VOLATILE
SECURITY INVOKER
SET search_path = ''
AS $$
DECLARE
    v_now timestamptz;
    v_day timestamptz;
    v_month timestamptz;
    v_daily bigint;
    v_monthly bigint;
BEGIN
    IF p_run_id IS NULL
       OR p_owner_id IS NULL
       OR length(trim(p_owner_id)) NOT BETWEEN 1 AND 128
       OR p_daily_limit IS NULL
       OR p_monthly_limit IS NULL
       OR p_daily_limit < 1
       OR p_monthly_limit < p_daily_limit THEN
        RETURN false;
    END IF;

    IF current_setting('transaction_isolation')
       <> 'read committed' THEN
        RETURN false;
    END IF;

    PERFORM pg_advisory_xact_lock(124580, 20261209);

    v_now := clock_timestamp();

    v_day := date_trunc('day', v_now AT TIME ZONE 'UTC')
             AT TIME ZONE 'UTC';

    v_month := date_trunc('month', v_now AT TIME ZONE 'UTC')
               AT TIME ZONE 'UTC';

    SELECT count(*) FILTER (WHERE started_at >= v_day),
           count(*)
    INTO v_daily, v_monthly
    FROM public.alma_research_runs
    WHERE started_at >= v_month;

    IF v_daily >= p_daily_limit
       OR v_monthly >= p_monthly_limit THEN
        RETURN false;
    END IF;

    INSERT INTO public.alma_research_runs
        (id, owner_id, started_at)
    VALUES
        (p_run_id, p_owner_id, v_now)
    ON CONFLICT (id) DO NOTHING;

    RETURN FOUND;
END;
$$;

REVOKE ALL ON FUNCTION
public.alma_research_reserve(uuid,text,integer,integer)
FROM PUBLIC, anon, authenticated, service_role;

GRANT EXECUTE ON FUNCTION
public.alma_research_reserve(uuid,text,integer,integer)
TO service_role;

COMMIT;
