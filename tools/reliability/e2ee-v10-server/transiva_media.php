<?php
declare(strict_types=1);

const TM_SITE = 'https://transiva.my.id/server/';

function tm_root(): string {
    // server/ lives below public_html/ on cPanel. A override is useful for staging.
    $root = rtrim(getenv('TRANSIVA_MEDIA_ROOT') ?: dirname(__DIR__, 2).'/transiva-media', '/');
    if (!str_starts_with($root, '/') || str_contains($root, '/..')) {
        throw new RuntimeException('Lokasi media tidak valid.');
    }
    $parent = realpath(dirname($root));
    if (!$parent || is_link($root)) throw new RuntimeException('Lokasi media tidak tersedia.');
    $root = $parent.'/'.basename($root);
    foreach ([dirname(__DIR__), $_SERVER['DOCUMENT_ROOT'] ?? ''] as $web) {
        if ($web === '') continue;
        $web = realpath($web);
        if ($web && ($root === $web || str_starts_with($root, $web.'/'))) {
            throw new RuntimeException('Lokasi media harus berada di luar document root.');
        }
    }
    return $root;
}

function tm_key_valid(string $key): bool {
    if (strlen($key) > 220) return false;
    return preg_match('~^(?:merchants/[1-9][0-9]*/(?:menu|topping|barber|shop|profile)|shop-catalog/[1-9][0-9]*/(?:menu|profile)|merchant-accounts/[1-9][0-9]*/profile|customers/[1-9][0-9]*/profile|drivers/[1-9][0-9]*/(?:public/(?:driver_photo|vehicle_photo)|private/(?:ktp_photo|sim_photo|stnk_photo|selfie_photo)))/[A-Za-z0-9_-]+\.(?:jpg|png|webp)$~D', $key) === 1;
}

function tm_directory(string $relative): string {
    if (!tm_key_valid($relative.'/probe.jpg')) throw new InvalidArgumentException('Folder media tidak valid.');
    $root = tm_root();
    if (!is_dir($root) && !@mkdir($root, 0700) && !is_dir($root)) throw new RuntimeException('Folder media belum dapat dibuat.');
    $dir = $root;
    foreach (explode('/', $relative) as $part) {
        $dir .= '/'.$part;
        if (is_link($dir) || (!is_dir($dir) && !@mkdir($dir, 0700) && !is_dir($dir))) {
            throw new RuntimeException('Folder media belum dapat ditulis.');
        }
    }
    return $dir;
}

function tm_file(string $key): ?string {
    if (!tm_key_valid($key)) return null;
    $root = tm_root();
    $path = $root.'/'.$key;
    return realpath($path) === $path && is_file($path) ? $path : null;
}

function tm_private(string $key): bool {
    return str_starts_with($key, 'drivers/') && str_contains($key, '/private/');
}

function tm_url(string $key): string {
    if (!tm_key_valid($key)) throw new InvalidArgumentException('Kunci foto tidak valid.');
    return TM_SITE.(tm_private($key) ? 'driver_document.php' : 'media_image.php').'?key='.rawurlencode($key);
}

function tm_url_key(string $url): ?string {
    foreach (['media_image.php','driver_document.php'] as $endpoint) {
        $prefix = TM_SITE.$endpoint.'?key=';
        if (!str_starts_with($url, $prefix)) continue;
        $key = rawurldecode(substr($url, strlen($prefix)));
        if (tm_key_valid($key) && tm_private($key) === ($endpoint === 'driver_document.php')) return $key;
    }
    return null;
}

function tm_mime(string $file): ?string {
    $mime = @getimagesize($file)['mime'] ?? '';
    return in_array($mime, ['image/jpeg','image/png','image/webp'], true) ? $mime : null;
}

function tm_extension(string $mime): string {
    return ['image/jpeg'=>'jpg','image/png'=>'png','image/webp'=>'webp'][$mime]
        ?? throw new InvalidArgumentException('Format foto tidak didukung.');
}

/** Immutable files allow retries without changing media already referenced by a committed row. */
function tm_write(string $dir, string $bytes, string $mime): string {
    $key = $dir.'/'.hash('sha256', $bytes).'.'.tm_extension($mime);
    $folder = tm_directory($dir);
    $target = $folder.'/'.basename($key);
    if (tm_file($key) !== null && hash_file('sha256', $target) === hash('sha256', $bytes)) return $key;
    if (is_link($target)) throw new RuntimeException('Lokasi file tidak valid.');
    $temporary = tempnam($folder, '.media-');
    if ($temporary === false) throw new RuntimeException('File sementara tidak dapat dibuat.');
    try {
        if (file_put_contents($temporary, $bytes) !== strlen($bytes)
            || tm_mime($temporary) !== $mime || !chmod($temporary, 0600)
            || !rename($temporary, $target)) {
            throw new RuntimeException('Foto tidak berhasil disimpan atau diverifikasi.');
        }
    } finally {
        if (is_file($temporary)) unlink($temporary);
    }
    return $key;
}

function tm_send(string $file, string $cache): void {
    $mime = tm_mime($file);
    if ($mime === null) { http_response_code(404); return; }
    header('Content-Type: '.$mime);
    header('Content-Length: '.filesize($file));
    header('Cache-Control: '.$cache);
    header('X-Content-Type-Options: nosniff');
    header('Referrer-Policy: no-referrer');
    if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'HEAD') readfile($file);
}

function tm_driver_dir(int $id, string $field): string {
    return 'drivers/'.$id.'/'.(in_array($field, ['driver_photo','vehicle_photo'], true) ? 'public' : 'private').'/'.$field;
}

/** Find historical files on this hosting only. No network fetches. */
function tm_legacy(string $value, array $folders, bool $appFirst = true): ?string {
    $parts = parse_url($value);
    if ($parts === false || (isset($parts['host']) && strtolower($parts['host']) !== 'transiva.my.id')) return null;
    $path = ltrim(rawurldecode($parts['path'] ?? ''), '/');
    $appOnly = str_starts_with($path, 'server/');
    if ($appOnly) $path = substr($path, 7);
    if (preg_match('~(?:^|/)(?:\.|\.\.)(?:/|$)|[\\\\\x00-\x1F]~', $path)) return null;
    foreach ($folders as $folder) {
        if (!str_starts_with($path, $folder.'/')) continue;
        $roots = ($appFirst || $appOnly) ? [__DIR__, dirname(__DIR__)] : [dirname(__DIR__), __DIR__];
        foreach ($roots as $root) {
            $base = realpath($root.'/'.$folder);
            $file = realpath($root.'/'.$path);
            if ($base === $root.'/'.$folder && $file && str_starts_with($file, $base.'/') && is_file($file)) return $file;
        }
    }
    return null;
}

const TM_BLOB_PREFIX = 'transiva-media:';

function tm_blob_key(string $value, string $dir): ?string {
    if (!str_starts_with($value, TM_BLOB_PREFIX)) return null;
    $key = substr($value, strlen(TM_BLOB_PREFIX));
    if (!tm_key_valid($key) || dirname($key) !== $dir) {
        throw new RuntimeException('Referensi foto salah outlet.');
    }
    return $key;
}

function tm_blob_bytes(string $value, string $dir): string {
    $key = tm_blob_key($value, $dir);
    if ($key === null) return $value;
    $file = tm_file($key);
    $bytes = $file ? file_get_contents($file) : false;
    if ($bytes === false) throw new RuntimeException('File foto katalog tidak tersedia.');
    return $bytes;
}

function tm_clone_menu_photo(string $url, int $outlet, string $kind): string {
    $key = tm_url_key($url);
    if ($key !== null && tm_private($key)) throw new DomainException('Foto menu tidak valid.', 422);
    $file = $key !== null
        ? tm_file($key)
        : tm_legacy($url, ['uploads/menu','uploads/menus','uploads/food','uploads/food_menus']);
    if ($file === null && $key === null) return $url; // External links and defaults.
    $mime = $file !== null ? tm_mime($file) : null;
    $bytes = $mime !== null ? file_get_contents($file) : false;
    if ($bytes === false) throw new RuntimeException('Foto menu sumber tidak dapat disalin.');
    return tm_url(tm_write('merchants/'.$outlet.'/'.$kind, $bytes, $mime));
}

/** Allows the existing admin image viewer to open a private document without a bearer header. */
function tm_admin_document_preview(string $url): string {
    $key = tm_url_key($url);
    if ($key === null || !tm_private($key)) return $url;
    $expiry = time()+180;
    return $url.'&expires='.$expiry.'&preview='.tm_document_preview_signature($key, $expiry);
}

function tm_document_preview_signature(string $key, int $expires): string {
    return hash_hmac('sha256', "transiva/admin-document-preview/v1\n".$key."\n".$expires, DEVICE_HASH_SECRET);
}

function tm_admin_document_previews(array $fields): array {
    foreach (['ktp_photo','sim_photo','stnk_photo','selfie_photo'] as $field) {
        if (isset($fields[$field])) $fields[$field] = tm_admin_document_preview((string)$fields[$field]);
    }
    return $fields;
}
