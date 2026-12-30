#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
ADB日志捕获工具 - 用于捕获Android应用的错误日志
支持不同级别的错误过滤和崩溃检测
"""

import subprocess
import sys
import time
import re
import argparse
from datetime import datetime
from pathlib import Path

class ADBLogCapture:
    def __init__(self, package_name="com.thanksplay.oldnetplay", adb_path=None):
        self.package_name = package_name
        self.log_file = None
        self.running = False
        
        # ADB路径
        if adb_path:
            self.adb_path = adb_path
        else:
            # 尝试查找ADB路径
            possible_paths = [
                "adb",  # 系统PATH
                r"C:\Users\li\AppData\Local\Android\Sdk\platform-tools\adb.exe",  # 默认Android SDK路径
                r"C:\Android\sdk\platform-tools\adb.exe",
                r"C:\Program Files\Android\Android Studio\platform-tools\adb.exe"
            ]
            
            self.adb_path = None
            for path in possible_paths:
                try:
                    result = subprocess.run([path, 'version'], 
                                            capture_output=True, text=True, timeout=5)
                    if result.returncode == 0:
                        self.adb_path = path
                        break
                except:
                    continue
            
            if not self.adb_path:
                self.adb_path = possible_paths[1]  # 使用默认路径
        
        # 错误级别定义
        self.error_levels = {
            'critical': ['FATAL', 'SIGABRT', 'SIGSEGV', 'crash', 'ANR'],
            'high': ['ERROR', 'Exception', 'Error', 'Failed'],
            'medium': ['WARNING', 'Warn', 'deprecated'],
            'low': ['INFO', 'DEBUG', 'VERBOSE']
        }
        
        # 当前过滤级别
        self.current_filter = 'medium'
        
    def check_adb(self):
        """检查ADB是否可用"""
        try:
            result = subprocess.run([self.adb_path, 'version'], 
                                    capture_output=True, text=True, timeout=5)
            if result.returncode == 0:
                print(f"✓ ADB可用: {self.adb_path}")
                return True
        except Exception as e:
            print(f"✗ ADB不可用: {e}")
            return False
        return False
    
    def check_device(self):
        """检查设备连接"""
        try:
            result = subprocess.run([self.adb_path, 'devices'], 
                                    capture_output=True, text=True, timeout=5)
            lines = result.stdout.strip().split('\n')
            devices = [line for line in lines[1:] if line.strip() and 'device' in line]
            
            if devices:
                if len(devices) == 1:
                    device_id = devices[0].split()[0]
                    print(f"✓ 设备已连接: {device_id}")
                    return device_id
                else:
                    print(f"\n检测到多个设备:")
                    for i, device in enumerate(devices):
                        device_id = device.split()[0]
                        print(f"  {i+1}. {device_id}")
                    
                    # 自动选择第一个设备
                    device_id = devices[0].split()[0]
                    print(f"\n自动选择设备: {device_id}")
                    return device_id
            else:
                print("✗ 没有检测到设备")
                return None
        except Exception as e:
            print(f"✗ 检查设备失败: {e}")
            return None
    
    def create_log_file(self):
        """创建日志文件"""
        timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
        log_dir = Path("logs")
        log_dir.mkdir(exist_ok=True)
        
        log_filename = f"logs/crash_log_{timestamp}.txt"
        self.log_file = open(log_filename, 'w', encoding='utf-8')
        print(f"✓ 日志文件已创建: {log_filename}")
        return log_filename
    
    def filter_log(self, line):
        """根据错误级别过滤日志"""
        if not line.strip():
            return False
        
        # 获取当前级别及以上的所有关键词
        levels = ['critical', 'high', 'medium', 'low']
        current_index = levels.index(self.current_filter)
        keywords = []
        
        for level in levels[:current_index + 1]:
            keywords.extend(self.error_levels[level])
        
        # 检查是否包含关键词
        line_upper = line.upper()
        return any(keyword.upper() in line_upper for keyword in keywords)
    
    def highlight_error(self, line):
        """高亮显示错误信息"""
        if any(keyword in line.upper() for keyword in self.error_levels['critical']):
            return f"\033[91m{line}\033[0m"  # 红色
        elif any(keyword in line.upper() for keyword in self.error_levels['high']):
            return f"\033[93m{line}\033[0m"  # 黄色
        elif any(keyword in line.upper() for keyword in self.error_levels['medium']):
            return f"\033[94m{line}\033[0m"  # 蓝色
        else:
            return line
    
    def detect_crash(self, line):
        """检测崩溃"""
        crash_keywords = [
            'FATAL', 'SIGABRT', 'SIGSEGV', 
            'AndroidRuntime', 'crash',
            'PROCESS ENDED'
        ]
        
        line_upper = line.upper()
        return any(keyword in line_upper for keyword in crash_keywords)
    
    def start_capture(self, filter_level='medium'):
        """开始捕获日志"""
        if not self.check_adb():
            return
        
        device_id = self.check_device()
        if not device_id:
            return
        
        self.current_filter = filter_level
        log_filename = self.create_log_file()
        
        print(f"\n{'='*60}")
        print(f"开始捕获日志 - 过滤级别: {filter_level.upper()}")
        print(f"设备ID: {device_id}")
        print(f"应用包名: {self.package_name}")
        print(f"日志文件: {log_filename}")
        print(f"{'='*60}")
        print("\n按 Ctrl+C 停止捕获\n")
        
        self.running = True
        
        try:
            # 清除之前的日志
            subprocess.run([self.adb_path, '-s', device_id, 'logcat', '-c'], timeout=5)
            
            # 开始捕获日志
            process = subprocess.Popen(
                [self.adb_path, '-s', device_id, 'logcat', '-v', 'time'],
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                encoding='utf-8',
                errors='replace',
                bufsize=1
            )
            
            crash_detected = False
            crash_lines = []
            
            for line in iter(process.stdout.readline, ''):
                if not self.running:
                    break
                
                # 过滤日志
                if self.filter_log(line):
                    # 写入文件
                    if self.log_file:
                        self.log_file.write(line)
                        self.log_file.flush()
                    
                    # 高亮显示
                    highlighted = self.highlight_error(line.rstrip())
                    print(highlighted)
                    
                    # 检测崩溃
                    if self.detect_crash(line):
                        crash_detected = True
                        crash_lines.append(line)
                        
                        # 收集崩溃前后的日志
                        print(f"\n{'!'*60}")
                        print("⚠️  检测到崩溃！正在收集详细信息...")
                        print(f"{'!'*60}\n")
                        
                        # 继续收集后续日志
                        for _ in range(50):
                            try:
                                next_line = process.stdout.readline()
                                if next_line:
                                    crash_lines.append(next_line)
                                    if self.log_file:
                                        self.log_file.write(next_line)
                                        self.log_file.flush()
                                    print(self.highlight_error(next_line.rstrip()))
                            except:
                                break
                        
                        # 保存崩溃信息
                        self.save_crash_report(crash_lines)
                        break
            
            process.terminate()
            
        except KeyboardInterrupt:
            print("\n\n捕获已停止")
        except Exception as e:
            print(f"\n捕获错误: {e}")
        finally:
            self.stop_capture()
    
    def save_crash_report(self, crash_lines):
        """保存崩溃报告"""
        timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
        crash_file = f"logs/crash_report_{timestamp}.txt"
        
        with open(crash_file, 'w', encoding='utf-8') as f:
            f.write(f"崩溃报告 - {timestamp}\n")
            f.write(f"{'='*60}\n")
            f.writelines(crash_lines)
        
        print(f"\n{'='*60}")
        print(f"✓ 崩溃报告已保存: {crash_file}")
        print(f"{'='*60}\n")
    
    def stop_capture(self):
        """停止捕获"""
        self.running = False
        if self.log_file:
            self.log_file.close()
            print("✓ 日志文件已关闭")
    
    def set_filter_level(self, level):
        """设置过滤级别"""
        if level in ['critical', 'high', 'medium', 'low']:
            self.current_filter = level
            print(f"✓ 过滤级别已设置为: {level.upper()}")
        else:
            print(f"✗ 无效的过滤级别: {level}")

def main():
    parser = argparse.ArgumentParser(description='ADB日志捕获工具 - Android应用崩溃检测')
    parser.add_argument('-l', '--level', 
                        choices=['critical', 'high', 'medium', 'low'],
                        default='medium',
                        help='日志过滤级别 (critical/high/medium/low, 默认: medium)')
    parser.add_argument('-p', '--package',
                        default='com.thanksplay.oldnetplay',
                        help='应用包名 (默认: com.thanksplay.oldnetplay)')
    
    args = parser.parse_args()
    
    print("\n" + "="*60)
    print("ADB日志捕获工具 - Android应用崩溃检测")
    print("="*60 + "\n")
    
    capture = ADBLogCapture(args.package)
    filter_level = args.level
    
    print(f"过滤级别: {filter_level.upper()}")
    print(f"应用包名: {args.package}")
    print("\n开始监控应用...")
    print("提示: 现在可以操作您的应用，脚本会自动捕获错误\n")
    
    capture.start_capture(filter_level)

if __name__ == "__main__":
    main()
