INSERT INTO plan_limits (
    plan,
    max_projects,
    max_concurrent_workspaces,
    monthly_workspace_seconds,
    max_storage_bytes,
    max_project_bytes,
    max_file_bytes,
    max_file_count,
    max_secrets_per_project,
    max_run_seconds,
    workspace_cpu_millis,
    workspace_memory_mb
) VALUES (
             'FREE',
             20,
             1,
             180000,         -- 50 hours
             2147483648,     -- 2 GB
             524288000,      -- 500 MB
             5242880,        -- 5 MB
             20000,
             50,
             1800,           -- 30 minutes
             1000,
             1024
         )
    ON CONFLICT (plan) DO NOTHING;

INSERT INTO reserved_usernames (name) VALUES
                                          ('admin'), ('administrator'), ('root'), ('support'), ('help'),
                                          ('api'), ('www'), ('app'), ('preview'), ('mail'),
                                          ('system'), ('staff'), ('security'), ('abuse'), ('status'),
                                          ('docs'), ('blog'), ('login'), ('signup'), ('settings'),
                                          ('null'), ('undefined')
    ON CONFLICT (name) DO NOTHING;

INSERT INTO templates (
    slug,
    name,
    framework,
    description,
    image_ref,
    starter_s3_key,
    default_run_config,
    default_db_engine,
    active,
    sort_order
) VALUES (
             'spring-boot',
             'Spring Boot',
             'SPRING_BOOT',
             'Starter Spring Boot project with H2 database.',
             '${spring_boot_image_ref}',
             '${spring_boot_starter_s3_key}',
             '{}'::jsonb,
             'H2',
             true,
             0
         )
    ON CONFLICT (slug) DO NOTHING;