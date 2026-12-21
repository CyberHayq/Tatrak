#!/usr/bin/env ruby
# Manual validator for the full Tatrak knowledge bundle.
require 'psych'
require 'date'
require 'time'
require 'open3'
require 'pathname'

class OkfValidator
  STATUSES = %w[draft stable deprecated].freeze
  DATE = /\d{4}-\d{2}-\d{2}/
  TIMESTAMP = /\A#{DATE}(?:[Tt]\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:[Zz]|[+-]\d{2}:\d{2}))?\z/
  INLINE_LINK = /(?<!\\)\[[^\]\n]*\]\(\s*(?:<([^>]+)>|((?:[^()\s]|\([^()\s]*\))+))/
  REFERENCE = /\A {0,3}\[(?!\^)[^\]]+\]:\s*(?:<([^>]+)>|(\S+))/

  attr_reader :diagnostics, :concepts, :unchecked_local_references

  def initialize(root, repository_paths: nil)
    @root = File.expand_path(root)
    @diagnostics = []
    @concepts = {}
    @paths = {}
    @replacements = []
    @repository_paths = repository_paths
    @unchecked_local_references = 0
  end

  def run
    if File.symlink?(@root)
      issue('index.md', 1, 'error', 'bundle root cannot be a symlink')
      return self
    end
    collect(@root)
    issue('index.md', 1, 'error', 'missing root index') unless @paths['index.md'] == :file
    @paths.each do |path, kind|
      validate_page(path) if kind == :file && path.end_with?('.md')
    end
    @replacements.each do |path, line, target|
      unless @concepts.key?(target) && target != path
        issue(path, line, 'error', 'superseded_by must name a different in-bundle concept')
      end
    end
    self
  end

  def issue(path, line, severity, message)
    @diagnostics << [path, line, severity, message]
  end

  def collect(directory)
    Dir.children(directory).sort.each do |name|
      next if name.start_with?('.')

      entry = File.join(directory, name)
      path = entry.delete_prefix(@root + '/')
      kind = File.lstat(entry).ftype
      case kind
      when 'file', 'directory'
        @paths[path] = kind.to_sym
        collect(entry) if kind == 'directory'
      when 'link'
        @paths[path] = :symlink
        issue(path, 1, 'warning', 'symlink skipped')
      end
    end
  end

  def frontmatter(lines)
    finish = lines.index.with_index { |line, index| index.positive? && line.chomp == '---' }
    unless finish
      issue(@page, 1, 'error', 'unclosed frontmatter')
      return [{}, lines.length]
    end

    yaml = lines[1...finish].join
    stream = Psych.parse_stream(yaml)
    mapping = stream.children.first&.root
    unless stream.children.size == 1 && mapping.is_a?(Psych::Nodes::Mapping)
      issue(@page, 1, 'error', 'frontmatter must be one YAML mapping')
      return [{}, finish + 1]
    end

    @field_lines = mapping.children.each_slice(2).to_h do |key, _|
      [key.respond_to?(:value) ? key.value : nil, key.start_line + 2]
    end
    check_yaml(mapping)
    data = Psych.safe_load(yaml, permitted_classes: [Date, Time], aliases: false)
    [data, finish + 1]
  rescue Psych::Exception, ArgumentError => error
    line = error.respond_to?(:line) ? error.line + 1 : 1
    issue(@page, line, 'error', "invalid YAML (#{error.message.lines.first.strip})")
    [{}, finish + 1]
  end

  def check_yaml(node, path = [])
    if node.tag || node.is_a?(Psych::Nodes::Alias)
      issue(@page, node.start_line + 2, 'error', 'explicit YAML tags and aliases are unsupported')
    end
    if node.is_a?(Psych::Nodes::Mapping)
      seen = {}
      node.children.each_slice(2) do |key, _|
        if !key.is_a?(Psych::Nodes::Scalar) || key.value == '<<'
          issue(@page, key.start_line + 2, 'error', 'YAML keys must be scalar and cannot merge mappings')
        elsif seen[key.value]
          issue(@page, key.start_line + 2, 'error', "duplicate YAML key #{key.value.inspect}")
        else
          seen[key.value] = true
        end
      end
      node.children.each_slice(2) do |key, value|
        check_yaml(key, [:key])
        check_yaml(value, path + [key.respond_to?(:value) ? key.value : nil])
      end
    elsif node.is_a?(Psych::Nodes::Scalar)
      if [%w[generated at], %w[verified at], %w[stale_after], %w[sources last_modified]].include?(path) &&
         !node.quoted && node.value.match?(/\A#{DATE}/) && !timestamp(node.value)
        issue(@page, node.start_line + 2, 'error', 'expected an RFC 3339 date or date-time')
      end
    else
      node.children&.each { |child| check_yaml(child, path) }
    end
  end

  def validate_page(path)
    @page = path
    @field_lines = {}
    lines = File.readlines(File.join(@root, path), encoding: 'UTF-8')
    unless lines.all?(&:valid_encoding?)
      issue(path, 1, 'error', 'expected UTF-8')
      return
    end

    has_frontmatter = lines.first&.chomp == '---'
    data, offset = has_frontmatter ? frontmatter(lines) : [{}, 0]
    body = markdown_lines(lines.drop(offset), offset)
    case path
    when %r{(?:\A|/)index\.md\z}
      if path == 'index.md'
        field_error('okf_version', 'expected quoted OKF version "0.3"') unless data['okf_version'] == '0.3'
        %w[title description].each { |key| require_string(data, key) }
      elsif has_frontmatter
        issue(path, 1, 'error', 'subdirectory index cannot have frontmatter')
      end
      unless body.any? { |line, _| line.match?(/^#+\s+\S/) } &&
             body.any? { |line, _| line.match?(/^\s*[-*+]\s+\[/) }
        issue(path, offset + 1, 'error', 'index needs a heading and a linked list entry')
      end
    when %r{\Alog/\d{4}-(?:0[1-9]|1[0-2])\.md\z}
      issue(path, 1, 'error', 'log archive cannot have frontmatter') if has_frontmatter
    when %r{(?:\A|/)log\.md\z}
      issue(path, 1, 'error', 'log cannot have frontmatter') if has_frontmatter
      previous = nil
      body.each do |line, number|
        next unless line.start_with?('## ')

        heading = line.delete_prefix('## ').strip
        if !heading.match?(/\A#{DATE}\z/) || !(date = timestamp(heading))
          issue(path, number, 'error', 'log date heading must be YYYY-MM-DD')
        elsif previous && date >= previous
          issue(path, number, 'error', 'log dates must be grouped newest first')
        else
          previous = date
        end
      end
      issue(path, 1, 'error', 'log needs a date heading') unless previous
    else
      if !data.key?('type')
        issue(path, 1, 'warning', 'Markdown without a concept type') unless has_frontmatter && data.empty?
      else
        @concepts[path] = true
        validate_concept(data)
      end
    end
    body.each do |line, number|
      line.scan(INLINE_LINK).each { |angle, bare| reference(angle || bare, number) }
      match = REFERENCE.match(line)
      reference(match[1] || match[2], number) if match
    end
  end

  def markdown_lines(lines, offset)
    fence = nil
    # shortcut: line-oriented Markdown, use a CommonMark parser if more syntax is needed.
    lines.each_with_index.filter_map do |line, index|
      marker = line[/\A {0,3}(`{3,}|~{3,})/, 1]
      if fence
        fence = nil if marker && marker.start_with?(fence) && line.strip == marker
        next
      elsif marker
        fence = marker
        next
      end
      [line.gsub(/(`+).*?\1(?!`)/) { |span| ' ' * span.size }, offset + index + 1]
    end
  end

  def validate_concept(data)
    %w[type title description status].each do |key|
      require_string(data, key)
    end
    field_error('tags', 'expected a list of strings') unless data['tags'].is_a?(Array) && data['tags'].all? { |tag| string?(tag) }
    field_error('status', "nonstandard status #{data['status'].inspect}") unless STATUSES.include?(data['status'])

    generated = data['generated']
    generated_at = nil
    if !generated.is_a?(Hash) || !string?(generated['by'])
      field_error('generated', 'expected generated mapping with by')
    elsif generated.key?('at')
      generated_at = check_timestamp('generated', generated['at'])
    end

    if data.key?('verified')
      events = data['verified'].is_a?(Hash) ? [data['verified']] : data['verified']
      if !events.is_a?(Array)
        field_error('verified', 'expected a verification mapping or list')
      else
        events.each do |event|
          unless event.is_a?(Hash) && string?(event['by'])
            field_error('verified', 'expected verification event with by and at')
            next
          end
          at = check_timestamp('verified', event['at'])
          if at && generated_at && at < generated_at
            issue(@page, field_line('verified'), 'warning', 'verification predates generation')
          end
        end
      end
    end
    if data['stale_after'] && data['stale_after'] != ''
      stale_after = check_timestamp('stale_after', data['stale_after'])
      if stale_after && Time.now >= stale_after
        issue(@page, field_line('stale_after'), 'warning', 'stale_after has passed')
      end
    end

    sources = data['sources']
    if !sources.is_a?(Array)
      field_error('sources', 'expected a source list')
    else
      sources.each do |source|
        unless source.is_a?(Hash) && string?(source['resource'])
          field_error('sources', 'expected source mapping with resource')
          next
        end
        resource = source['resource']
        kind = source['x-tatrak-source-kind']
        if kind != 'descriptor' && (kind == 'external-local' || path_like?(resource))
          reference(resource, field_line('sources'))
        end
        check_timestamp('sources', source['last_modified']) if source.key?('last_modified')
      end
    end

    if data.key?('resource') && require_string(data, 'resource')
      reference(data['resource'], field_line('resource'))
    end
    if data.key?('superseded_by') && require_string(data, 'superseded_by')
      field_error('superseded_by', 'requires deprecated status') unless data['status'] == 'deprecated'
      target = reference(data['superseded_by'], field_line('superseded_by'))
      @replacements << [@page, field_line('superseded_by'), target]
    end
  end

  def path_like?(value)
    value.match?(%r{\A(?:[a-z][\w+.-]*:|/|\./|\.\./|~/)}i) ||
      value.match?(%r{\A[^\s]+(?:/|\.[a-z0-9]+(?:[?#].*)?)\z}i) ||
      value.match?(%r{\A[^\s]+/[^\s]+\z}) || value == '.'
  end

  def reference(value, line)
    if value.start_with?('~/') || value.match?(/\Afile:/i)
      @unchecked_local_references += 1
      return
    end
    return if value.start_with?('//') || value.match?(/\A[a-z][\w+.-]*:/i)

    path = value.split(/[?#]/, 2).first.to_s
    return @page if path.empty?

    path = path.gsub(/%([0-9a-f]{2})/i) { Regexp.last_match(1).to_i(16).chr }.force_encoding('UTF-8')
    if !path.valid_encoding? || path.include?("\0")
      issue(@page, line, 'error', "invalid local reference: #{value}")
      return
    end
    parts = path.start_with?('/') ? [] : @page.split('/')[0...-1]
    path.split('/').each do |part|
      next if part.empty? || part == '.'
      if part == '..'
        if parts.empty?
          repository_reference(value, path, line)
          return
        end
        parts.pop
      else
        parts << part
      end
    end
    target = parts.join('/')
    if parts.each_index.any? { |index| @paths[parts[0..index].join('/')] == :symlink }
      issue(@page, line, 'warning', "symlink reference unchecked: #{value}")
      return
    end
    return target if target.empty? || @paths.key?(target)

    issue(@page, line, 'error', "broken bundle reference: #{value}")
    nil
  end

  def repository_reference(value, path, line)
    if @repository_paths.nil?
      @unchecked_local_references += 1
      return
    end

    target = Pathname.new(File.join('knowledge', File.dirname(@page), path)).cleanpath.to_s
    return if @repository_paths.key?(target)

    if target == '..' || target.start_with?('../') || target == 'build' || target.start_with?('build/')
      @unchecked_local_references += 1
    else
      issue(@page, line, 'error', "broken repository reference: #{value}")
    end
  end

  def timestamp(value)
    return value if value.is_a?(Time)
    value = value.iso8601 if value.is_a?(Date)
    return unless value.is_a?(String) && value.match?(TIMESTAMP)

    date = Date.iso8601(value[0, 10], Date::GREGORIAN)
    return Time.utc(date.year, date.month, date.day) if value.size == 10
    return if value[11, 2].to_i > 23 || value[14, 2].to_i > 59 || value[17, 2].to_i > 60
    return if value[-3] == ':' && (value[-5, 2].to_i > 23 || value[-2, 2].to_i > 59)

    Time.iso8601(value.upcase)
  rescue ArgumentError
    nil
  end

  def check_timestamp(key, value)
    result = timestamp(value)
    field_error(key, 'expected an RFC 3339 date or date-time') unless result
    result
  end

  def string?(value)
    value.is_a?(String) && !value.strip.empty?
  end

  def require_string(data, key)
    return true if string?(data[key])

    field_error(key, 'expected a nonempty string')
    false
  end

  def field_line(key)
    @field_lines.fetch(key, 1)
  end

  def field_error(key, message)
    issue(@page, field_line(key), 'error', "#{key}: #{message}")
  end
end

if ARGV == ['--self-test']
  require 'tmpdir'
  Dir.mktmpdir('validate-okf-') do |root|
    File.write("#{root}/index.md", "---\nokf_version: \"0.3\"\ntitle: Demo\ndescription: Example\n---\n# Demo\n* [Page](/page.md)\n")
    File.write("#{root}/log.md", "# Log\n## 2026-02-01\nEntry.\n## 2026-01-01\nEntry.\n")
    Dir.mkdir("#{root}/log")
    File.write("#{root}/log/2026-01.md", "# January\n## 2026-01-01 — historical heading\n[Live log](/log.md)\n")
    valid = <<~MD
      ---
      type: Reference
      title: Example
      description: A page
      tags: [demo]
      status: stable
      sources: [{ resource: "all lab records" }]
      generated: { by: "human:demo", at: 2026-02-01 }
      verified: { by: "human:demo", at: "2026-02-02T12:00:00+04:00" }
      x-demo: true
      ---
      [Root](index.md#demo)
      [Reference][root]
      [root]: /index.md
      `[code](missing.md)`
    MD
    page = "#{root}/page.md"
    File.write(page, valid)
    result = OkfValidator.new(root).run
    abort "positive case failed: #{result.diagnostics.inspect}" unless result.diagnostics.empty?
    File.write("#{root}/old.md", valid.sub('status: stable', "status: deprecated\nsuperseded_by: /page.md"))
    abort 'deprecated redirect failed' unless OkfValidator.new(root).run.diagnostics.empty?
    File.write(page, valid.sub('2026-02-02T12:00:00+04:00', '2026-01-01') + "[outside](../secret.md)\n")
    result = OkfValidator.new(root).run
    abort 'warning case failed' unless result.diagnostics.map { |entry| entry[2] } == ['warning'] &&
                                      result.unchecked_local_references == 1
    File.write(page, valid.sub('all lab records', '../src/Tracked.kt').sub(
      '"../src/Tracked.kt"', '"../src/Tracked.kt", x-tatrak-source-kind: external-local'
    ) + "[tracked directory](../src/)\n[missing](../src/Missing.kt)\n" \
        "[artifact](../build/report.md)\n[neighbor](../../other/README.md)\n[home](~/local.md)\n")
    result = OkfValidator.new(root, repository_paths: { 'src' => true, 'src/Tracked.kt' => true }).run
    abort 'repository links check failed' unless result.unchecked_local_references == 3 &&
      result.diagnostics.map { |entry| entry.drop(2) } == [['error', 'broken repository reference: ../src/Missing.kt']]
    File.write(page, valid.sub('status: stable', "status: active\nstatus: active\nsuperseded_by: /log.md") +
                    "[broken](missing.md)\n")
    File.write("#{root}/invalid-date.md", valid.sub('at: 2026-02-01', 'at: "2026-02-30"'))
    File.write("#{root}/missing-offset.md", valid.sub('at: 2026-02-01', 'at: 2026-02-01T10:00:00'))
    File.write("#{root}/unsafe.md", "---\ntype: !ruby/object:Object {}\n---\n")
    errors = OkfValidator.new(root).run.diagnostics.select { |entry| entry[2] == 'error' }
    %w[duplicate nonstandard broken superseded_by invalid].each do |word|
      abort "negative case missed #{word}" unless errors.any? { |entry| entry[3].include?(word) }
    end
    %w[invalid-date.md missing-offset.md].each do |path|
      abort "negative case missed #{path}" unless errors.any? { |entry| entry[0] == path && entry[3].include?('RFC 3339') }
    end
  end
  puts 'self-test passed'
elsif ARGV.empty?
  repository = File.expand_path('..', __dir__)
  tracked, error, status = Open3.capture3('git', '-C', repository, 'ls-files', '--cached', '-z')
  abort "Cannot list tracked repository paths: #{error.strip}" unless status.success?
  repository_paths = { '.' => true }
  tracked.split("\0").each do |path|
    until repository_paths.key?(path)
      repository_paths[path] = true
      path = File.dirname(path)
    end
  end
  validator = OkfValidator.new(File.join(repository, 'knowledge'), repository_paths: repository_paths).run
  validator.diagnostics.each { |path, line, severity, message| puts "#{path}:#{line}: #{severity}: #{message}" }
  errors = validator.diagnostics.count { |entry| entry[2] == 'error' }
  puts "#{validator.concepts.size} concepts, #{errors} errors, #{validator.diagnostics.size - errors} warnings"
  puts "Skipped #{validator.unchecked_local_references} external local references"
  exit(errors.zero? ? 0 : 1)
else
  abort 'Usage: ruby tools/validate-okf.rb [--self-test]'
end
