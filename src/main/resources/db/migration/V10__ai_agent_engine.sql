ALTER TABLE projects ADD COLUMN IF NOT EXISTS auto_chase_email BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE projects ADD COLUMN IF NOT EXISTS ai_brief_summary TEXT;

ALTER TABLE uploaded_files ADD COLUMN IF NOT EXISTS ai_status VARCHAR(20) NOT NULL DEFAULT 'PENDING';
ALTER TABLE uploaded_files ADD COLUMN IF NOT EXISTS ai_feedback TEXT;
ALTER TABLE uploaded_files ADD COLUMN IF NOT EXISTS verified_at TIMESTAMP;

CREATE TABLE agent_jobs (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    uploaded_file_id BIGINT REFERENCES uploaded_files(id) ON DELETE CASCADE,
    job_type VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 3,
    next_run_at TIMESTAMP NOT NULL DEFAULT NOW(),
    last_error TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_agent_jobs_status_next_run ON agent_jobs(status, next_run_at);

CREATE TABLE agent_logs (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    uploaded_file_id BIGINT REFERENCES uploaded_files(id) ON DELETE SET NULL,
    agent_name VARCHAR(30) NOT NULL,
    action VARCHAR(50) NOT NULL,
    summary TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_agent_logs_project_created ON agent_logs(project_id, created_at DESC);
