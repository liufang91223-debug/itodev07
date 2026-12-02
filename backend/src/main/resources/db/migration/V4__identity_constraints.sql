-- Resolve duplicate legacy accounts/grants during the staging reconciliation before importing.
ALTER TABLE admin_users ADD UNIQUE KEY uq_admin_login_account(login_account);
ALTER TABLE role_menu_permissions ADD UNIQUE KEY uq_role_menu(role_id,menu_key);
