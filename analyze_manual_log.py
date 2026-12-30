#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
手动日志分析工具 - 分析手动保存的logcat日志
自动提取关键错误信息
"""

import re
import sys
from datetime import datetime
from pathlib import Path
from collections import defaultdict

class LogAnalyzer:
    def __init__(self, log_file_path):
        self.log_file_path = Path(log_file_path)
        self.errors = []
        self.warnings = []
        self.crashes = []
        self.app_logs = []
        
        self.error_patterns = {
            'fatal': [
                r'FATAL',
                r'SIGABRT',
                r'SIGSEGV',
                r'Fatal signal',
                r'crash',
            ],
            'error': [
                r'\sE\s',  # Error级别日志
                r'ERROR',
                r'Exception',
                r'Error:',
                r'Failed',
            ],
            'warning': [
                r'\sW\s',  # Warning级别日志
                r'WARNING',
                r'Warn',
            ]
        }
        
        self.app_package = 'com.thanksplay.oldnetplay'
    
    def read_log_file(self):
        """读取日志文件"""
        if not self.log_file_path.exists():
            print(f"❌ 日志文件不存在: {self.log_file_path}")
            return False
        
        try:
            with open(self.log_file_path, 'r', encoding='utf-8', errors='ignore') as f:
                self.lines = f.readlines()
            print(f"✓ 成功读取日志文件，共 {len(self.lines)} 行")
            return True
        except Exception as e:
            print(f"❌ 读取日志文件失败: {e}")
            return False
    
    def is_app_log(self, line):
        """判断是否是应用日志"""
        return self.app_package in line
    
    def categorize_line(self, line):
        """对日志行进行分类"""
        # 检查是否是崩溃
        for pattern in self.error_patterns['fatal']:
            if re.search(pattern, line, re.IGNORECASE):
                return 'fatal'
        
        # 检查是否是错误
        for pattern in self.error_patterns['error']:
            if re.search(pattern, line, re.IGNORECASE):
                return 'error'
        
        # 检查是否是警告
        for pattern in self.error_patterns['warning']:
            if re.search(pattern, line, re.IGNORECASE):
                return 'warning'
        
        return None
    
    def analyze_logs(self):
        """分析日志"""
        print("\n" + "="*60)
        print("开始分析日志...")
        print("="*60)
        
        for i, line in enumerate(self.lines):
            line = line.rstrip()
            if not line.strip():
                continue
            
            category = self.categorize_line(line)
            is_app = self.is_app_log(line)
            
            if category == 'fatal':
                self.crashes.append({
                    'line_num': i + 1,
                    'content': line,
                    'is_app': is_app
                })
            elif category == 'error':
                self.errors.append({
                    'line_num': i + 1,
                    'content': line,
                    'is_app': is_app
                })
            elif category == 'warning':
                self.warnings.append({
                    'line_num': i + 1,
                    'content': line,
                    'is_app': is_app
                })
            
            # 收集应用相关日志
            if is_app:
                self.app_logs.append({
                    'line_num': i + 1,
                    'content': line,
                    'category': category
                })
        
        print(f"✓ 分析完成")
    
    def print_summary(self):
        """打印摘要"""
        print("\n" + "="*60)
        print("日志分析摘要")
        print("="*60)
        
        print(f"\n📊 统计信息:")
        print(f"  总行数: {len(self.lines)}")
        print(f"  应用相关日志: {len(self.app_logs)}")
        print(f"  崩溃: {len(self.crashes)}")
        print(f"  错误: {len(self.errors)}")
        print(f"  警告: {len(self.warnings)}")
    
    def print_crashes(self):
        """打印崩溃信息"""
        if not self.crashes:
            print("\n✅ 没有发现崩溃")
            return
        
        print("\n" + "="*60)
        print(f"🔴 崩溃信息 (共 {len(self.crashes)} 条)")
        print("="*60)
        
        # 只显示应用相关的崩溃
        app_crashes = [c for c in self.crashes if c['is_app']]
        other_crashes = [c for c in self.crashes if not c['is_app']]
        
        if app_crashes:
            print(f"\n应用崩溃 ({len(app_crashes)} 条):")
            for crash in app_crashes[:10]:  # 只显示前10条
                print(f"\n  行 {crash['line_num']}: {crash['content']}")
        
        if other_crashes:
            print(f"\n其他崩溃 ({len(other_crashes)} 条):")
            for crash in other_crashes[:5]:  # 只显示前5条
                print(f"\n  行 {crash['line_num']}: {crash['content']}")
    
    def print_errors(self):
        """打印错误信息"""
        # 只显示应用相关的错误
        app_errors = [e for e in self.errors if e['is_app']]
        
        if not app_errors:
            print("\n✅ 没有发现应用相关错误")
            return
        
        print("\n" + "="*60)
        print(f"🟡 应用错误 (共 {len(app_errors)} 条)")
        print("="*60)
        
        for error in app_errors[:20]:  # 只显示前20条
            print(f"\n  行 {error['line_num']}: {error['content']}")
    
    def print_warnings(self):
        """打印警告信息"""
        # 只显示应用相关的警告
        app_warnings = [w for w in self.warnings if w['is_app']]
        
        if not app_warnings:
            print("\n✅ 没有发现应用相关警告")
            return
        
        print("\n" + "="*60)
        print(f"🔵 应用警告 (共 {len(app_warnings)} 条)")
        print("="*60)
        
        for warning in app_warnings[:15]:  # 只显示前15条
            print(f"\n  行 {warning['line_num']}: {warning['content']}")
    
    def save_report(self, output_file=None):
        """保存分析报告"""
        if not output_file:
            timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
            output_file = f"logs/analysis_report_{timestamp}.txt"
        
        output_path = Path(output_file)
        output_path.parent.mkdir(exist_ok=True)
        
        with open(output_path, 'w', encoding='utf-8') as f:
            f.write("="*60 + "\n")
            f.write("日志分析报告\n")
            f.write(f"分析时间: {datetime.now().strftime('%Y-%m-%d %H:%M:%S')}\n")
            f.write("="*60 + "\n\n")
            
            f.write("📊 统计信息:\n")
            f.write(f"  总行数: {len(self.lines)}\n")
            f.write(f"  应用相关日志: {len(self.app_logs)}\n")
            f.write(f"  崩溃: {len(self.crashes)}\n")
            f.write(f"  错误: {len(self.errors)}\n")
            f.write(f"  警告: {len(self.warnings)}\n\n")
            
            # 写入崩溃信息
            app_crashes = [c for c in self.crashes if c['is_app']]
            if app_crashes:
                f.write("="*60 + "\n")
                f.write(f"🔴 应用崩溃 ({len(app_crashes)} 条)\n")
                f.write("="*60 + "\n\n")
                for crash in app_crashes:
                    f.write(f"行 {crash['line_num']}: {crash['content']}\n")
            
            # 写入错误信息
            app_errors = [e for e in self.errors if e['is_app']]
            if app_errors:
                f.write("\n" + "="*60 + "\n")
                f.write(f"🟡 应用错误 ({len(app_errors)} 条)\n")
                f.write("="*60 + "\n\n")
                for error in app_errors:
                    f.write(f"行 {error['line_num']}: {error['content']}\n")
            
            # 写入警告信息
            app_warnings = [w for w in self.warnings if w['is_app']]
            if app_warnings:
                f.write("\n" + "="*60 + "\n")
                f.write(f"🔵 应用警告 ({len(app_warnings)} 条)\n")
                f.write("="*60 + "\n\n")
                for warning in app_warnings:
                    f.write(f"行 {warning['line_num']}: {warning['content']}\n")
        
        print(f"\n✓ 分析报告已保存: {output_path}")
    
    def run(self):
        """运行分析"""
        if not self.read_log_file():
            return
        
        self.analyze_logs()
        self.print_summary()
        self.print_crashes()
        self.print_errors()
        self.print_warnings()
        self.save_report()

def main():
    log_file = r"c:\Users\li\AndroidStudioProjects\Oldnetplay\手动log"
    
    print("\n" + "="*60)
    print("手动日志分析工具")
    print("="*60)
    print(f"\n日志文件: {log_file}")
    
    analyzer = LogAnalyzer(log_file)
    analyzer.run()

if __name__ == "__main__":
    main()
