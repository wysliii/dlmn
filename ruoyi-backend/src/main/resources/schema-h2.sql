CREATE TABLE IF NOT EXISTS load_project (
  project_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  parent_id BIGINT NOT NULL DEFAULT 0,
  ancestors VARCHAR(500) NOT NULL DEFAULT '0',
  node_type VARCHAR(16) NOT NULL DEFAULT 'PROJECT',
  order_num INT NOT NULL DEFAULT 0,
  project_code VARCHAR(64) NOT NULL,
  project_name VARCHAR(128) NOT NULL,
  region_name VARCHAR(128) DEFAULT '默认区域',
  province_name VARCHAR(64) DEFAULT '',
  city_name VARCHAR(64) DEFAULT '',
  district_name VARCHAR(64) DEFAULT '',
  location_address VARCHAR(255) DEFAULT '',
  longitude DECIMAL(10, 6) DEFAULT NULL,
  latitude DECIMAL(10, 6) DEFAULT NULL,
  voltage_level VARCHAR(32) DEFAULT '10kV',
  default_year INT NOT NULL DEFAULT 2026,
  scene_type VARCHAR(32) NOT NULL DEFAULT 'GENERAL',
  remark VARCHAR(500) DEFAULT NULL,
  create_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_proj_code ON load_project (project_code, del_token);
CREATE INDEX IF NOT EXISTS idx_proj_parent ON load_project (parent_id, order_num);

CREATE TABLE IF NOT EXISTS load_import_batch (
  batch_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  batch_no VARCHAR(64) NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  meter_code VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER',
  meter_name VARCHAR(128) DEFAULT '默认表计',
  granularity_min INT NOT NULL DEFAULT 60,
  record_count INT NOT NULL DEFAULT 0,
  date_range VARCHAR(128) DEFAULT NULL,
  remark VARCHAR(500) DEFAULT NULL,
  create_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_batch_proj ON load_import_batch (project_id);

CREATE TABLE IF NOT EXISTS load_raw_data (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  batch_id BIGINT NOT NULL,
  meter_code VARCHAR(128) NOT NULL DEFAULT 'DEFAULT_METER',
  source_file VARCHAR(255) DEFAULT NULL,
  data_date DATE NOT NULL,
  sample_mode VARCHAR(64) NOT NULL DEFAULT '表计采样',
  time_point CHAR(5) NOT NULL,
  hour_index INT NOT NULL,
  active_power DECIMAL(16, 6) NOT NULL,
  reactive_power DECIMAL(16, 6) NOT NULL,
  sample_count INT NOT NULL DEFAULT 1,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_raw_proj_date_hour ON load_raw_data (project_id, data_date, hour_index);
CREATE INDEX IF NOT EXISTS idx_raw_batch_id ON load_raw_data (batch_id);

CREATE TABLE IF NOT EXISTS load_aggregated_data (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  data_date DATE NOT NULL,
  sample_mode VARCHAR(64) NOT NULL DEFAULT '表计采样',
  time_point CHAR(5) NOT NULL,
  hour_index INT NOT NULL,
  total_active_power DECIMAL(16, 6) NOT NULL,
  total_reactive_power DECIMAL(16, 6) NOT NULL,
  source_table_count INT NOT NULL DEFAULT 1,
  is_complete_day INT NOT NULL DEFAULT 1,
  quality_status VARCHAR(32) NOT NULL DEFAULT 'NORMAL',
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_agg_proj_date_hour ON load_aggregated_data (project_id, data_date, hour_index, del_token);

CREATE TABLE IF NOT EXISTS load_sim_task (
  task_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  task_name VARCHAR(128) NOT NULL,
  sim_year INT NOT NULL,
  algorithm_code VARCHAR(64) NOT NULL DEFAULT 'STL_FOURIER_AR',
  neighbor_k INT NOT NULL DEFAULT 3,
  ar_rho DECIMAL(6, 3) NOT NULL DEFAULT 0.550,
  noise_sigma DECIMAL(6, 4) NOT NULL DEFAULT 0.0000,
  known_days_count INT NOT NULL DEFAULT 0,
  simulated_days_count INT NOT NULL DEFAULT 0,
  total_hours INT NOT NULL DEFAULT 8760,
  total_active_energy DECIMAL(20, 6) DEFAULT 0,
  peak_active_power DECIMAL(16, 6) DEFAULT 0,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);

CREATE TABLE IF NOT EXISTS load_simulated_8760 (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  sim_task_id BIGINT NOT NULL,
  sim_year INT NOT NULL,
  hour_of_year INT NOT NULL,
  data_date DATE NOT NULL,
  month_num INT NOT NULL,
  day_type VARCHAR(20) NOT NULL,
  sample_mode VARCHAR(64) NOT NULL,
  time_point CHAR(5) NOT NULL,
  hour_index INT NOT NULL,
  active_power DECIMAL(16, 6) NOT NULL,
  reactive_power DECIMAL(16, 6) NOT NULL,
  data_source_type VARCHAR(32) NOT NULL,
  ref_dates VARCHAR(500) DEFAULT NULL,
  algorithm_used VARCHAR(64) DEFAULT NULL,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_sim8760_task_date_hour ON load_simulated_8760 (sim_task_id, data_date, hour_index);
CREATE INDEX IF NOT EXISTS idx_sim8760_proj_task_hoy ON load_simulated_8760 (project_id, sim_task_id, hour_of_year);

CREATE TABLE IF NOT EXISTS sys_load_calendar (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 0,
  cal_date DATE NOT NULL,
  cal_year INT NOT NULL,
  cal_month INT NOT NULL,
  day_of_week INT NOT NULL,
  day_type VARCHAR(20) NOT NULL,
  holiday_name VARCHAR(64) DEFAULT NULL,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_cal_proj_date ON sys_load_calendar (project_id, cal_date, del_token);
CREATE INDEX IF NOT EXISTS idx_cal_proj_ym_type ON sys_load_calendar (project_id, cal_year, cal_month, day_type);

CREATE TABLE IF NOT EXISTS sys_user (
  user_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(64) NOT NULL,
  nick_name VARCHAR(64) NOT NULL,
  password VARCHAR(200) NOT NULL,
  status CHAR(1) NOT NULL DEFAULT '0',
  data_scope CHAR(1) NOT NULL DEFAULT '0',
  pwd_ver BIGINT NOT NULL DEFAULT 0,
  department VARCHAR(128) DEFAULT '',
  post_name VARCHAR(64) DEFAULT '',
  phone VARCHAR(32) DEFAULT '',
  email VARCHAR(128) DEFAULT '',
  login_fail_count INT NOT NULL DEFAULT 0,
  locked_flag INT NOT NULL DEFAULT 0,
  lock_until TIMESTAMP DEFAULT NULL,
  lock_reason VARCHAR(255) DEFAULT '',
  last_login_time TIMESTAMP DEFAULT NULL,
  last_login_ip VARCHAR(128) DEFAULT '',
  pwd_update_time TIMESTAMP DEFAULT NULL,
  must_change_pwd INT NOT NULL DEFAULT 0,
  account_expire_time TIMESTAMP DEFAULT NULL,
  create_by VARCHAR(64) DEFAULT 'admin',
  update_by VARCHAR(64) DEFAULT '',
  update_time TIMESTAMP DEFAULT NULL,
  remark VARCHAR(500) DEFAULT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_username ON sys_user (username, del_token);

CREATE TABLE IF NOT EXISTS sys_role (
  role_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_key VARCHAR(64) NOT NULL,
  role_name VARCHAR(64) NOT NULL,
  permissions VARCHAR(1000) NOT NULL,
  status CHAR(1) NOT NULL DEFAULT '0',
  data_scope CHAR(1) NOT NULL DEFAULT '1',
  remark VARCHAR(500) DEFAULT NULL,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_role_key ON sys_role (role_key, del_token);

CREATE TABLE IF NOT EXISTS sys_user_role (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS sys_role_project (
  role_id BIGINT NOT NULL,
  project_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, project_id)
);

CREATE TABLE IF NOT EXISTS sys_user_project (
  user_id BIGINT NOT NULL,
  project_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, project_id)
);

CREATE TABLE IF NOT EXISTS sys_menu (
  menu_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  menu_name VARCHAR(50) NOT NULL,
  parent_id BIGINT DEFAULT 0,
  order_num INT DEFAULT 0,
  path VARCHAR(200) DEFAULT '',
  component VARCHAR(255) DEFAULT NULL,
  menu_type CHAR(1) DEFAULT '',
  visible CHAR(1) DEFAULT '0',
  status CHAR(1) DEFAULT '0',
  perms VARCHAR(100) DEFAULT NULL,
  icon VARCHAR(100) DEFAULT '#',
  remark VARCHAR(500) DEFAULT '',
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);

CREATE TABLE IF NOT EXISTS sys_role_menu (
  role_id BIGINT NOT NULL,
  menu_id BIGINT NOT NULL,
  PRIMARY KEY (role_id, menu_id)
);

CREATE TABLE IF NOT EXISTS load_quality_issue (
  issue_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  data_date DATE DEFAULT NULL,
  rule_code VARCHAR(64) NOT NULL,
  severity VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
  status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  summary VARCHAR(1000) NOT NULL,
  day_avg_power DECIMAL(16, 6) DEFAULT NULL,
  night_avg_power DECIMAL(16, 6) DEFAULT NULL,
  daily_energy DECIMAL(20, 6) DEFAULT NULL,
  handle_action VARCHAR(32) DEFAULT NULL,
  handle_by VARCHAR(64) DEFAULT NULL,
  handle_time TIMESTAMP DEFAULT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_qual_proj_date ON load_quality_issue (project_id, data_date);
CREATE INDEX IF NOT EXISTS idx_qual_proj_status ON load_quality_issue (project_id, status);

CREATE TABLE IF NOT EXISTS manual_day_data (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  data_date DATE NOT NULL,
  hourly_values TEXT NOT NULL,
  remark VARCHAR(500) DEFAULT NULL,
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_manual_proj_date ON manual_day_data (project_id, data_date, del_token);

CREATE TABLE IF NOT EXISTS load_project_module_config (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  module_key VARCHAR(64) NOT NULL,
  config_json LONGTEXT NOT NULL,
  result_json LONGTEXT DEFAULT NULL,
  stale_flag INT NOT NULL DEFAULT 0,
  stale_reason VARCHAR(255) DEFAULT NULL,
  update_by VARCHAR(64) DEFAULT 'admin',
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_proj_module_cfg ON load_project_module_config (project_id, module_key, del_token);

CREATE TABLE IF NOT EXISTS load_categorized_dataset (
  dataset_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL DEFAULT 1,
  category VARCHAR(32) NOT NULL,
  dataset_name VARCHAR(128) NOT NULL,
  file_name VARCHAR(255) DEFAULT NULL,
  unit VARCHAR(16) NOT NULL DEFAULT 'kW',
  scale_factor DECIMAL(12, 6) NOT NULL DEFAULT 1.000000,
  reference_cap_kw DECIMAL(12, 2) DEFAULT NULL,
  point_count INT NOT NULL DEFAULT 0,
  series_mode VARCHAR(32) NOT NULL DEFAULT 'FULL_8760',
  total_energy_kwh DECIMAL(20, 4) DEFAULT 0,
  peak_power_kw DECIMAL(16, 4) DEFAULT 0,
  timestamps_json LONGTEXT DEFAULT NULL,
  series_json LONGTEXT NOT NULL,
  is_default INT NOT NULL DEFAULT 1,
  remark VARCHAR(500) DEFAULT NULL,
  create_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_cat_ds_proj_cat ON load_categorized_dataset (project_id, category);

CREATE TABLE IF NOT EXISTS sys_logininfor (
  info_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_name VARCHAR(64) NOT NULL DEFAULT '',
  nick_name VARCHAR(64) DEFAULT '',
  role_key VARCHAR(64) DEFAULT '',
  ipaddr VARCHAR(128) DEFAULT '',
  login_location VARCHAR(255) DEFAULT '',
  browser VARCHAR(128) DEFAULT '',
  os VARCHAR(128) DEFAULT '',
  user_agent VARCHAR(512) DEFAULT '',
  login_type VARCHAR(32) NOT NULL DEFAULT 'LOGIN',
  status CHAR(1) NOT NULL DEFAULT '0',
  msg VARCHAR(500) DEFAULT '',
  login_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_login_user_time ON sys_logininfor (user_name, login_time);
CREATE INDEX IF NOT EXISTS idx_login_status_time ON sys_logininfor (status, login_time);
CREATE INDEX IF NOT EXISTS idx_login_time ON sys_logininfor (login_time);

CREATE TABLE IF NOT EXISTS sys_oper_log (
  oper_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(64) NOT NULL DEFAULT '',
  business_type INT NOT NULL DEFAULT 0,
  method VARCHAR(200) DEFAULT '',
  request_method VARCHAR(16) DEFAULT '',
  operator_type INT NOT NULL DEFAULT 1,
  oper_name VARCHAR(64) DEFAULT '',
  oper_nick_name VARCHAR(64) DEFAULT '',
  role_key VARCHAR(64) DEFAULT '',
  project_id BIGINT DEFAULT NULL,
  project_name VARCHAR(128) DEFAULT NULL,
  oper_url VARCHAR(255) DEFAULT '',
  oper_ip VARCHAR(128) DEFAULT '',
  oper_location VARCHAR(255) DEFAULT '',
  browser VARCHAR(128) DEFAULT '',
  os VARCHAR(128) DEFAULT '',
  oper_param LONGTEXT DEFAULT NULL,
  json_result LONGTEXT DEFAULT NULL,
  status INT NOT NULL DEFAULT 0,
  error_msg VARCHAR(2000) DEFAULT '',
  oper_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  cost_time BIGINT NOT NULL DEFAULT 0,
  record_hash VARCHAR(64) DEFAULT NULL,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_oper_name_time ON sys_oper_log (oper_name, oper_time);
CREATE INDEX IF NOT EXISTS idx_oper_proj_time ON sys_oper_log (project_id, oper_time);
CREATE INDEX IF NOT EXISTS idx_oper_btype_time ON sys_oper_log (business_type, oper_time);
CREATE INDEX IF NOT EXISTS idx_oper_time ON sys_oper_log (oper_time);

CREATE TABLE IF NOT EXISTS weather_grid_index (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  region_code VARCHAR(16) NOT NULL,
  province VARCHAR(64) NOT NULL,
  city VARCHAR(64) NOT NULL,
  lat DECIMAL(9, 6) NOT NULL,
  lon DECIMAL(9, 6) NOT NULL,
  altitude DECIMAL(8, 2) NOT NULL DEFAULT 0.00,
  data_source VARCHAR(32) NOT NULL,
  file_path VARCHAR(512) NOT NULL,
  row_count INT NOT NULL DEFAULT 8760,
  checksum_sha256 CHAR(64) DEFAULT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'READY',
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT chk_weather_lat CHECK (lat BETWEEN -90.000000 AND 90.000000),
  CONSTRAINT chk_weather_lon CHECK (lon BETWEEN -180.000000 AND 180.000000),
  CONSTRAINT chk_weather_source CHECK (data_source IN ('NSRDB', 'PVGIS'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_weather_region_code ON weather_grid_index (region_code);
CREATE INDEX IF NOT EXISTS idx_weather_lat_lon ON weather_grid_index (lat, lon);
CREATE INDEX IF NOT EXISTS idx_weather_province_city ON weather_grid_index (province, city);
CREATE INDEX IF NOT EXISTS idx_weather_source_status ON weather_grid_index (data_source, status);

CREATE TABLE IF NOT EXISTS sys_map_config (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  provider VARCHAR(32) NOT NULL DEFAULT 'AMAP',
  enabled INT NOT NULL DEFAULT 1,
  amap_key VARCHAR(256) NOT NULL DEFAULT '',
  amap_security_code VARCHAR(256) NOT NULL DEFAULT '',
  remark VARCHAR(500) DEFAULT '',
  config_json TEXT,
  update_by VARCHAR(64) DEFAULT '',
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_map_provider ON sys_map_config (provider, del_token);

CREATE TABLE IF NOT EXISTS sys_security_policy (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  policy_key VARCHAR(32) NOT NULL DEFAULT 'DEFAULT',
  login_lock_enabled INT NOT NULL DEFAULT 1,
  max_login_attempts INT NOT NULL DEFAULT 5,
  lock_mode VARCHAR(16) NOT NULL DEFAULT 'TIMED',
  lock_duration_minutes INT NOT NULL DEFAULT 10,
  ip_lock_enabled INT NOT NULL DEFAULT 1,
  ip_max_attempts INT NOT NULL DEFAULT 30,
  ip_lock_minutes INT NOT NULL DEFAULT 5,
  pwd_min_length INT NOT NULL DEFAULT 6,
  pwd_require_uppercase INT NOT NULL DEFAULT 0,
  pwd_require_lowercase INT NOT NULL DEFAULT 0,
  pwd_require_digit INT NOT NULL DEFAULT 0,
  pwd_require_special INT NOT NULL DEFAULT 0,
  force_pwd_change_on_reset INT NOT NULL DEFAULT 0,
  remark VARCHAR(500) DEFAULT '',
  update_by VARCHAR(64) DEFAULT 'admin',
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_sec_policy_key ON sys_security_policy (policy_key, del_token);

CREATE TABLE IF NOT EXISTS load_project_survey (
  survey_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  template_type VARCHAR(32) NOT NULL DEFAULT 'GOV_AGENCY',
  survey_status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
  unit_name VARCHAR(200) DEFAULT '',
  contact_name VARCHAR(64) DEFAULT '',
  contact_phone VARCHAR(64) DEFAULT '',
  building_area_m2 DECIMAL(16, 2) DEFAULT NULL,
  roof_area_m2 DECIMAL(16, 2) DEFAULT NULL,
  heating_area_m2 DECIMAL(16, 2) DEFAULT NULL,
  transformer_total_kva DECIMAL(16, 2) DEFAULT NULL,
  annual_elec_fee_wan DECIMAL(16, 4) DEFAULT NULL,
  annual_water_fee_wan DECIMAL(16, 4) DEFAULT NULL,
  annual_gas_fee_wan DECIMAL(16, 4) DEFAULT NULL,
  annual_heating_fee_wan DECIMAL(16, 4) DEFAULT NULL,
  total_energy_fee_wan DECIMAL(16, 4) DEFAULT NULL,
  completeness_pct INT NOT NULL DEFAULT 0,
  filled_item_count INT NOT NULL DEFAULT 0,
  total_item_count INT NOT NULL DEFAULT 0,
  survey_json LONGTEXT NOT NULL,
  remark VARCHAR(1000) DEFAULT '',
  survey_date VARCHAR(32) DEFAULT '',
  surveyor_name VARCHAR(64) DEFAULT '',
  update_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_survey_proj ON load_project_survey (project_id, del_token);
CREATE INDEX IF NOT EXISTS idx_survey_type_status ON load_project_survey (template_type, survey_status);

CREATE TABLE IF NOT EXISTS load_project_survey_file (
  file_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  survey_id BIGINT DEFAULT NULL,
  section_code VARCHAR(64) NOT NULL DEFAULT 'OTHER',
  item_label VARCHAR(128) DEFAULT '',
  original_name VARCHAR(255) NOT NULL,
  storage_path VARCHAR(512) NOT NULL,
  content_type VARCHAR(128) DEFAULT 'application/octet-stream',
  file_size BIGINT NOT NULL DEFAULT 0,
  is_image INT NOT NULL DEFAULT 0,
  upload_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  del_flag CHAR(1) NOT NULL DEFAULT '0'
);
CREATE INDEX IF NOT EXISTS idx_survey_file_proj_sec ON load_project_survey_file (project_id, section_code);

CREATE TABLE IF NOT EXISTS load_project_survey_share (
  share_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id BIGINT NOT NULL,
  share_token VARCHAR(64) NOT NULL,
  enabled INT NOT NULL DEFAULT 1,
  expire_time TIMESTAMP DEFAULT NULL,
  allow_upload INT NOT NULL DEFAULT 1,
  remark VARCHAR(500) DEFAULT '',
  create_by VARCHAR(64) DEFAULT 'admin',
  create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  update_by VARCHAR(64) DEFAULT 'admin',
  update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  last_access_time TIMESTAMP DEFAULT NULL,
  last_save_time TIMESTAMP DEFAULT NULL,
  last_filler_name VARCHAR(64) DEFAULT '',
  save_count INT NOT NULL DEFAULT 0,
  del_flag CHAR(1) NOT NULL DEFAULT '0',
  del_token BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_survey_share_proj ON load_project_survey_share (project_id, del_token);
CREATE UNIQUE INDEX IF NOT EXISTS uk_survey_share_token ON load_project_survey_share (share_token);




