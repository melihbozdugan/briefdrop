-- Asynchronous AI file conversion jobs.
-- Quota counting uses (user_id, created_at, status); output objects are removed
-- by ProjectDeletionService after the project transaction commits.

CREATE TABLE file_conversion_jobs (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    uploaded_file_id BIGINT NOT NULL REFERENCES uploaded_files(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    source_filename VARCHAR(300),
    target_format VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 3,
    next_run_at TIMESTAMP NOT NULL DEFAULT NOW(),
    custom_instruction TEXT,
    handwriting_hint BOOLEAN NOT NULL DEFAULT FALSE,
    output_filename VARCHAR(300),
    output_storage_key VARCHAR(500),
    output_content_type VARCHAR(150),
    output_size BIGINT,
    warnings_json TEXT,
    verified_cell_count INT NOT NULL DEFAULT 0,
    error_message TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMP
);

CREATE INDEX idx_file_conversion_jobs_status_next_run
    ON file_conversion_jobs(status, next_run_at);
CREATE INDEX idx_file_conversion_jobs_user_created
    ON file_conversion_jobs(user_id, created_at);
CREATE INDEX idx_file_conversion_jobs_project
    ON file_conversion_jobs(project_id);
CREATE INDEX idx_file_conversion_jobs_uploaded_file
    ON file_conversion_jobs(uploaded_file_id);
